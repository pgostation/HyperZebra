/**
 * The bus of the original SCSI Manager (_SCSIDispatch $A815; SCSI.h, Inside Macintosh: Devices). A volume's driver refNum names
 * its drive's SCSI ID (a SCSI driver sits in unit 32 + ID, so ID = -33 - refNum), and the drives the volumes report are on the
 * bus: the fixed disk at 6 and, while a CD image is mounted, the CD-ROM drive at 5. They name themselves (INQUIRY), are ready
 * (TEST UNIT READY) and refuse every other command as a drive refuses one it does not know: the volumes are host folders, with
 * no blocks to hand out and none a disk tool could write. Nobody answers at the other IDs.
 *
 * King's Edit asks the drive of every volume whether it is removable; with nobody at ID 6 it tried again for 5 seconds each
 * before its first dialog. Loony Labyrinth looks for its CD here.
 */
final class ScsiBus68k {
	private static final int NO_ERR=0,SC_COMM_ERR=2,SC_BAD_PARMS_ERR=4,SC_PHASE_ERR=5,SC_COMPARE_ERR=6,SC_SEQUENCE_ERR=8,SC_COMPL_PHASE_ERR=10;
	/** Transfer instruction blocks: a word opcode and two longs. */
	private static final int SC_INC=1,SC_NO_INC=2,SC_ADD=3,SC_MOVE=4,SC_LOOP=5,SC_NOP=6,SC_STOP=7,SC_COMP=8,TIB_SIZE=10;
	private static final int TEST_UNIT_READY=0x00,REQUEST_SENSE=0x03,INQUIRY=0x12;
	private static final int GOOD=0,CHECK_CONDITION=2;
	/** Sense keys and additional codes of a refused command. */
	private static final int ILLEGAL_REQUEST=5,INVALID_COMMAND=0x20,INVALID_FIELD=0x24;
	/** A TIB that never reaches scStop (it has run into other data) ends here. */
	private static final int MAX_INSTRUCTIONS=1<<20;

	private final Toolbox68k tb;
	private final M68kMemory memory;
	/** The SCSI ID of the drive selected, -1 while the bus is free. */
	private int selected=-1;
	/** The answer of the command sent to it (null before SCSICmd) and how much of it has been read. */
	private byte[] answer;
	private int sent,status;
	/** Why the last command was refused, for REQUEST SENSE. */
	private int senseKey,senseCode;

	ScsiBus68k(Toolbox68k tb){this.tb=tb;memory=tb.memory;}

	/** The selector word is on the stack (SCSIReset pushes 0); each routine pops its own arguments and returns an OSErr. */
	boolean dispatch(M68kCpu cpu) throws M68kException {
		int selector=memory.readWord(cpu.a[7]);cpu.a[7]+=2;
		int sp=cpu.a[7],args,result;
		switch(selector){
			case 0:args=0;free();result=NO_ERR;break;                                 // SCSIReset
			case 1:args=0;result=NO_ERR;break;                                        // SCSIGet: the bus is ours
			case 2:case 11:args=2;result=select((short)memory.readWord(sp));break;    // SCSISelect/SCSISelAtn(targetID)
			case 3:args=6;result=command(memory.readLong(sp+2),(short)memory.readWord(sp));break; // SCSICmd(buffer, count)
			case 4:args=12;result=complete(memory.readLong(sp+8),memory.readLong(sp+4));break; // SCSIComplete(VAR stat, VAR message, wait)
			case 5:case 8:args=4;result=read(memory.readLong(sp));break;              // SCSIRead/SCSIRBlind(tib)
			case 6:case 9:args=4;result=answer==null?SC_SEQUENCE_ERR:SC_PHASE_ERR;break; // SCSIWrite/SCSIWBlind(tib): no command here takes data
			case 10:args=0;result=0;break;                                            // SCSIStat: the bus signals are not followed
			case 12:args=4;result=SC_SEQUENCE_ERR;break;                              // SCSIMsgIn(VAR message)
			case 13:args=2;result=selected<0?SC_SEQUENCE_ERR:NO_ERR;break;            // SCSIMsgOut(message): IDENTIFY after SCSISelAtn
			default:throw new M68kMacApiException(cpu.pc,0xa815,"SCSIDispatch selector "+selector);
		}
		cpu.a[7]+=args;memory.writeWord(cpu.a[7],result);return true;
	}

	private void free(){selected=-1;answer=null;sent=0;}

	private int select(int id){
		free();if(!present(id))return SC_COMM_ERR;
		selected=id;return NO_ERR;
	}
	/** Whether a volume's own driver (not one a program installed) says its drive has this ID. */
	private boolean present(int id){
		int driver=-33-id;
		if(tb.files==null||driver!=FileManager68k.DISK_DRIVER_REF&&driver!=FileManager68k.CD_DRIVER_REF)return false;
		FileManager68k files=tb.files.fileManager;
		for(int i=0;i<files.volumes.size();i++)if(!files.guestDrives.containsKey(i)&&files.driverRefOf(i)==driver)return true;
		return false;
	}

	private int command(int buffer,int count) throws M68kException {
		if(selected<0)return SC_SEQUENCE_ERR;
		byte[] c=new byte[Math.max(6,Math.min(16,count))];for(int i=0;i<Math.min(count,c.length);i++)c[i]=(byte)memory.readByte(buffer+i);
		int unit=c[1]>>5&7,room=c[4]&0xff;answer=new byte[0];sent=0;status=GOOD;
		switch(c[0]&0xff){
			case TEST_UNIT_READY:if(unit!=0)refuse(INVALID_FIELD);break;
			case REQUEST_SENSE:{byte[] sense=new byte[18];sense[0]=0x70;sense[2]=(byte)senseKey;sense[7]=10;sense[12]=(byte)senseCode;
				answer=java.util.Arrays.copyOf(sense,Math.min(room,sense.length));senseKey=senseCode=0;break;}
			case INQUIRY:if((c[1]&1)!=0)refuse(INVALID_FIELD);else answer=java.util.Arrays.copyOf(identity(unit),Math.min(room,36));break; // no vital product data
			default:refuse(INVALID_COMMAND);
		}
		return NO_ERR;
	}
	private void refuse(int code){status=CHECK_CONDITION;senseKey=ILLEGAL_REQUEST;senseCode=code;}
	/** The standard INQUIRY data: device type, removable medium, SCSI-2, vendor, product and revision. */
	private byte[] identity(int unit){
		boolean cd=-33-selected==FileManager68k.CD_DRIVER_REF;
		byte[] d=new byte[36];d[0]=(byte)(unit!=0?0x7f:cd?5:0);d[1]=(byte)(cd?0x80:0);d[2]=2;d[3]=2;d[4]=31; // $7F: no such logical unit
		byte[] names=("HZebra  "+(cd?"HyperZebra CD   ":"HyperZebra Disk ")+"1.0 ").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		System.arraycopy(names,0,d,8,names.length);return d;
	}

	/** Runs the transfer instruction block: the drive's answer goes where its instructions say (they are updated in place). */
	private int read(int tib) throws M68kException {
		if(answer==null)return SC_SEQUENCE_ERR;
		for(int n=0;n<MAX_INSTRUCTIONS;n++){
			int opcode=memory.readWord(tib),first=memory.readLong(tib+2),second=memory.readLong(tib+6);
			switch(opcode){
				case SC_INC:case SC_NO_INC:case SC_COMP:{
					boolean same=true;
					for(int i=0;i<second;i++){
						if(sent>=answer.length)return SC_PHASE_ERR; // the drive has said all it has to say
						int b=answer[sent++]&0xff;
						if(opcode!=SC_COMP)memory.writeByte(first+i,b);else if(memory.readByte(first+i)!=b)same=false;}
					if(!same)return SC_COMPARE_ERR;
					if(opcode==SC_INC)memory.writeLong(tib+2,first+second);
					break;}
				case SC_ADD:memory.writeLong(first,memory.readLong(first)+second);break;
				case SC_MOVE:memory.writeLong(second,memory.readLong(first));break;
				case SC_LOOP:memory.writeLong(tib+6,second-1);if(second-1>0){tib+=first;continue;}break;
				case SC_NOP:break;
				case SC_STOP:return NO_ERR;
				default:return SC_BAD_PARMS_ERR;
			}
			tib+=TIB_SIZE;
		}
		return SC_BAD_PARMS_ERR;
	}

	/** The end of the command: its status byte, COMMAND COMPLETE, and the bus is free again. */
	private int complete(int statusPtr,int messagePtr) throws M68kException {
		if(answer==null){free();return SC_SEQUENCE_ERR;}
		if(statusPtr!=0)memory.writeWord(statusPtr,status);
		if(messagePtr!=0)memory.writeWord(messagePtr,0);
		boolean unread=sent<answer.length;free();
		return unread?SC_COMPL_PHASE_ERR:NO_ERR;
	}
}
