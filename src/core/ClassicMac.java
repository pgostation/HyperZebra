/**
 * What HyperTalk and the classic Mac code (the 68K VM: its externals and programs) agree on about the Mac they show, so a
 * script and an external see the same: the System's version, the computer's and the startup disk's names, the ids of
 * HyperCard's own windows and the speed the VM runs at by default. The VM's constants are these (Toolbox68k, FileSystem68k,
 * Xcmd68k), and HyperTalk reads them here without the VM (src/layers.txt).
 */
final class ClassicMac {
	private ClassicMac(){}

	/** System 7.5.5: what HyperZebra's own HyperCard reports ("the systemVersion") and the XCMDs of its stacks see. */
	static final int SYSTEM_VERSION=0x0755;
	static final String SYSTEM_VERSION_STRING="7.5.5";
	/** The computer's name, as Sharing Setup keeps it ('STR ' -16413): never the host's own. */
	static final String COMPUTER_NAME="HyperZebra";
	/** Name of the startup disk seen by programs: the folder that holds the virtual System Folder. */
	static final String BOOT_VOLUME_NAME="HyperZebra HD";
	/** HyperCard's card window's and message box's records (their WindowPtr) in every external's VM, and so their "id" in
	 *  HyperTalk (Xcmd68k). */
	static final int CARD_WINDOW_RECORD=0x00100000, MESSAGE_WINDOW_RECORD=CARD_WINDOW_RECORD+0xa0;
	/** The VM's speed by default in million instructions per second, a fast 68LC040 (Toolbox68k.DEFAULT_MIPS). */
	static final int DEFAULT_MIPS=32;
}
