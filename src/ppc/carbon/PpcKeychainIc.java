import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Keychain Manager and the Internet Config additions for PowerPC programs (KeychainLib and CarbonLib's copy,
 * InternetConfig's CarbonLib 1.1 calls), apart from URL Access (PpcUrlAccess: the network) so the browser's player has them.
 * <p>
 * <b>Keychain</b> (KeychainCore.h / KeychainHI.h, Keychain 2.0): a Keychain Manager is installed but no keychain exists and
 * none can be made - finds answer errKCItemNotFound, adds and unlocks errKCNoDefaultKeychain. Items made with KCNewItem
 * live in memory for the run (their attributes and data can be set and read back) but can never be added. No secret is
 * stored anywhere.
 * <p>
 * <b>Internet Config</b>: ICParseURL / ICLaunchURL find the URL around the selection as IC did (angle brackets, "URL:",
 * "name@address" with the hint); ICCreateGURLEvent builds the 'GURL' Apple event, ICSendGURLEvent opens its URL in the
 * host's browser (Sandbox OPEN_URL gate, as {@link PpcCarbon}'s ICLaunchURL). ICSetPref values are kept for the run and
 * read back by ICGetPref, over the defaults PpcCarbon's ICFindPrefHandle provides.
 */
final class PpcKeychainIc {
	private final PpcRuntime rt;
	private final M68kMemory memory;
	PpcKeychainIc(PpcRuntime rt){this.rt=rt;this.memory=rt.memory;icFile=new PpcInternetConfig(rt);}
	private int arg(int i) throws M68kCpuException {return rt.arg(i);}
	private void ret(int v){rt.ret(v);}
	static final int NO_ERR=0,PARAM_ERR=-50,FNF_ERR=-43,PERM_ERR=-54,MEM_FULL_ERR=-108,USER_CANCELED=-128;
	private static byte[] long4(long v){int i=(int)Math.min(0xffffffffL,Math.max(0,v));return new byte[]{(byte)(i>>>24),(byte)(i>>>16),(byte)(i>>>8),(byte)i};}
	private static int u4(byte[] b,int o){return (b[o]&0xff)<<24|(b[o+1]&0xff)<<16|(b[o+2]&0xff)<<8|b[o+3]&0xff;}
	static int fourcc(String s){return u4(s.getBytes(StandardCharsets.ISO_8859_1),0);}

	void define(PpcLibraries l){defineKeychain(l);defineInternetConfig(l);}

	// ================================================================== Keychain Manager: installed, no keychain

	static final int KC_VERSION=0x02008000;
	static final int KC_NO_SUCH_KEYCHAIN=-25294,KC_INVALID_KEYCHAIN=-25295,KC_DUPLICATE_CALLBACK=-25297,KC_INVALID_CALLBACK=-25298,
		KC_ITEM_NOT_FOUND=-25300,KC_BUFFER_TOO_SMALL=-25301,KC_NO_SUCH_ATTR=-25303,KC_INVALID_ITEM=-25304,KC_INVALID_SEARCH=-25305,
		KC_NO_DEFAULT_KEYCHAIN=-25307,KC_READ_ONLY_ATTR=-25309;
	/** An item made by KCNewItem: in this run's memory only, never in a keychain. */
	private static final class KcItem {int itemClass,creator;final Map<Integer,byte[]> attributes=new HashMap<Integer,byte[]>();byte[] data=new byte[0];}
	private final Map<Integer,KcItem> kcItems=new HashMap<Integer,KcItem>();
	private final Set<Integer> kcCallbacks=new HashSet<Integer>();
	private boolean kcInteractionAllowed=true;

	private void defineKeychain(PpcLibraries l){
		l.register(null,"KCGetKeychainManagerVersion",(r,c)->{if(arg(0)!=0)memory.writeLong(arg(0),KC_VERSION);ret(0);}); // KeychainManagerAvailable() passes NULL
		l.register(null,"KCCountKeychains",(r,c)->ret(0));
		l.register(null,"KCGetIndKeychain",(r,c)->{out(arg(1),0);ret(KC_NO_SUCH_KEYCHAIN);});
		l.register(null,"KCGetDefaultKeychain",(r,c)->{out(arg(0),0);ret(KC_NO_DEFAULT_KEYCHAIN);});
		l.register(null,"KCSetDefaultKeychain",(r,c)->ret(KC_INVALID_KEYCHAIN));
		l.register(null,"KCGetStatus",(r,c)->{out(arg(1),0);ret(arg(0)==0?KC_NO_DEFAULT_KEYCHAIN:KC_INVALID_KEYCHAIN);});
		l.register(null,"KCMakeKCRefFromFSSpec",(r,c)->{out(arg(1),0);ret(KC_NO_SUCH_KEYCHAIN);});
		l.register(null,"KCMakeKCRefFromAlias",(r,c)->{out(arg(1),0);ret(KC_NO_SUCH_KEYCHAIN);});
		l.register(null,"KCMakeAliasFromKCRef",(r,c)->{out(arg(1),0);ret(KC_INVALID_KEYCHAIN);});
		l.register(null,"KCReleaseKeychain",(r,c)->{out(arg(0),0);ret(0);});
		l.register(null,"KCGetKeychainName",(r,c)->{if(arg(1)!=0)memory.writeByte(arg(1),0);ret(KC_INVALID_KEYCHAIN);});
		l.register(null,"kcgetkeychainname",(r,c)->{if(arg(1)!=0)memory.writeByte(arg(1),0);ret(KC_INVALID_KEYCHAIN);});
		l.register(null,"KCGetKeychain",(r,c)->{out(arg(1),0);ret(kcItems.containsKey(arg(0))?KC_NO_SUCH_KEYCHAIN:KC_INVALID_ITEM);});
		for(String name:new String[]{"KCUnlock","kcunlock","KCLock","KCChangeSettings"})
			l.register(null,name,(r,c)->ret(arg(0)==0?KC_NO_DEFAULT_KEYCHAIN:KC_INVALID_KEYCHAIN));
		for(String name:new String[]{"KCCreateKeychain","kccreatekeychain"}) // the new-keychain dialog, "cancelled": no keychain is ever made
			l.register(null,name,(r,c)->{out(arg(1),0);ret(USER_CANCELED);});
		l.register(null,"KCSetInteractionAllowed",(r,c)->{kcInteractionAllowed=(arg(0)&0xff)!=0;ret(0);});
		l.register(null,"KCIsInteractionAllowed",(r,c)->ret(kcInteractionAllowed?1:0));
		l.register(null,"KCAddCallback",(r,c)->{if(arg(0)==0){ret(KC_INVALID_CALLBACK);return;}ret(kcCallbacks.add(arg(0))?0:KC_DUPLICATE_CALLBACK);}); // never called: nothing ever changes
		l.register(null,"KCRemoveCallback",(r,c)->ret(kcCallbacks.remove(arg(0))?0:KC_INVALID_CALLBACK));
		// items
		l.register(null,"KCNewItem",(r,c)->{ // (itemClass, itemCreator, length, data, *item)
			if(arg(4)==0){ret(PARAM_ERR);return;}
			KcItem it=new KcItem();it.itemClass=arg(0);it.creator=arg(1);if(arg(3)!=0&&arg(2)>0)it.data=memory.readBytes(arg(3),arg(2));
			int p=rt.allocate(8,4);memory.writeLong(p,0x4b436974);kcItems.put(p,it);memory.writeLong(arg(4),p);ret(0);});
		l.register(null,"KCSetAttribute",(r,c)->{ // (item, KCAttribute *{tag, length, data})
			KcItem it=kcItems.get(arg(0));if(it==null){ret(KC_INVALID_ITEM);return;}if(arg(1)==0){ret(PARAM_ERR);return;}
			int tag=memory.readLong(arg(1)),n=memory.readLong(arg(1)+4),data=memory.readLong(arg(1)+8);
			if(tag==fourcc("clas")){ret(KC_READ_ONLY_ATTR);return;}
			byte[] v=data==0||n<=0?new byte[0]:memory.readBytes(data,n);
			if(tag==fourcc("crtr")&&v.length>=4)it.creator=u4(v,0);else it.attributes.put(tag,v);ret(0);});
		l.register(null,"KCGetAttribute",(r,c)->{ // (item, KCAttribute *, *actualLength)
			KcItem it=kcItems.get(arg(0));if(it==null){ret(KC_INVALID_ITEM);return;}if(arg(1)==0){ret(PARAM_ERR);return;}
			int tag=memory.readLong(arg(1));byte[] v=tag==fourcc("clas")?long4(it.itemClass&0xffffffffL):tag==fourcc("crtr")?long4(it.creator&0xffffffffL):it.attributes.get(tag);
			if(v==null){ret(KC_NO_SUCH_ATTR);return;}
			out(arg(2),v.length);int room=memory.readLong(arg(1)+4),data=memory.readLong(arg(1)+8);
			if(room<v.length||data==0&&v.length>0){ret(KC_BUFFER_TOO_SMALL);return;}
			if(v.length>0)memory.load(data,v);memory.writeLong(arg(1)+4,v.length);ret(0);});
		l.register(null,"KCSetData",(r,c)->{KcItem it=kcItems.get(arg(0));if(it==null){ret(KC_INVALID_ITEM);return;}it.data=arg(2)==0||arg(1)<=0?new byte[0]:memory.readBytes(arg(2),arg(1));ret(0);});
		l.register(null,"KCGetData",(r,c)->{ // (item, maxLength, data, *actualLength)
			KcItem it=kcItems.get(arg(0));if(it==null){ret(KC_INVALID_ITEM);return;}
			out(arg(3),it.data.length);if(arg(2)==0||arg(1)<it.data.length){ret(arg(2)==0?0:KC_BUFFER_TOO_SMALL);return;}
			memory.load(arg(2),it.data);ret(0);});
		l.register(null,"KCReleaseItem",(r,c)->{if(arg(0)==0){ret(PARAM_ERR);return;}int p=memory.readLong(arg(0));
			if(kcItems.remove(p)==null){ret(p==0?0:KC_INVALID_ITEM);return;}memory.free(p);memory.writeLong(arg(0),0);ret(0);});
		l.register(null,"KCAddItem",(r,c)->ret(kcItems.containsKey(arg(0))?KC_NO_DEFAULT_KEYCHAIN:KC_INVALID_ITEM));
		for(String name:new String[]{"KCUpdateItem","KCDeleteItem"})l.register(null,name,(r,c)->ret(KC_INVALID_ITEM)); // no item is in a keychain
		l.register(null,"KCCopyItem",(r,c)->{out(arg(2),0);ret(kcItems.containsKey(arg(0))?KC_INVALID_KEYCHAIN:KC_INVALID_ITEM);});
		l.register(null,"KCFindFirstItem",(r,c)->{out(arg(2),0);out(arg(3),0);ret(KC_ITEM_NOT_FOUND);});
		l.register(null,"KCFindNextItem",(r,c)->{out(arg(1),0);ret(arg(0)==0?KC_INVALID_SEARCH:KC_ITEM_NOT_FOUND);});
		l.register(null,"KCReleaseSearch",(r,c)->{out(arg(0),0);ret(0);});
		l.register(null,"KCFindX509Certificates",(r,c)->{out(arg(4),0);ret(KC_ITEM_NOT_FOUND);});
		l.register(null,"KCChooseCertificate",(r,c)->{out(arg(1),0);ret(KC_ITEM_NOT_FOUND);});
		// passwords: (Pascal and C-string variants) - the item pointer is the last argument, *actualLength the one before for finds
		kcFind(l,8,"KCFindAppleSharePassword","kcfindapplesharepassword");
		kcFind(l,9,"KCFindInternetPassword","kcfindinternetpassword");
		kcFind(l,10,"KCFindInternetPasswordWithPath","kcfindinternetpasswordwithpath");
		kcFind(l,5,"KCFindGenericPassword","kcfindgenericpassword");
		kcAdd(l,7,"KCAddAppleSharePassword","kcaddapplesharepassword");
		kcAdd(l,8,"KCAddInternetPassword","kcaddinternetpassword");
		kcAdd(l,9,"KCAddInternetPasswordWithPath","kcaddinternetpasswordwithpath");
		kcAdd(l,4,"KCAddGenericPassword","kcaddgenericpassword");
	}
	private void out(int p,int v) throws M68kCpuException {if(p!=0)memory.writeLong(p,v);}
	/** A password search: nothing is found (no keychain); *actualLength and *item are cleared. */
	private void kcFind(PpcLibraries l,int itemArg,String... names){for(String name:names)l.register(null,name,(r,c)->{out(arg(itemArg-1),0);out(arg(itemArg),0);ret(KC_ITEM_NOT_FOUND);});}
	/** Adding a password: there is no default keychain to add it to (and nothing is stored). */
	private void kcAdd(PpcLibraries l,int itemArg,String... names){for(String name:names)l.register(null,name,(r,c)->{out(arg(itemArg),0);ret(KC_NO_DEFAULT_KEYCHAIN);});}

	// ================================================================== Internet Config

	static final int IC_PREF_NOT_FOUND=-666,IC_PERM_ERR=-667,IC_TRUNCATED=-670,IC_NO_URL=-673,BAD_COMPONENT_INSTANCE=0x80008001;
	static final int IC_NO_PERM=0,IC_READ_ONLY_PERM=1;
	private static final int ATTR_NO_CHANGE=-1,ATTR_LOCKED=1;
	private static final int TYPE_CHAR=0x54455854,KEY_DIRECT_OBJECT=0x2d2d2d2d,GURL=0x4755524c,TYPE_APPL_SIGNATURE=0x7369676e;
	/** Preferences set by the program in this run, by lower-cased key: {key bytes, value}; deleted ones are in {@link #icDeleted}. */
	private Map<String,byte[][]> icValues=new LinkedHashMap<String,byte[][]>();
	private Map<String,Integer> icAttributes=new HashMap<String,Integer>();
	private Set<String> icDeleted=new HashSet<String>();
	/** An Internet Config profile (InternetConfig.h's profile routines): a name and a preference set of its own - the three maps
	 *  above are the current profile's. Profile 1, "Default", is the one there is at start-up. */
	private static final class IcProfile {
		byte[] name;final Map<String,byte[][]> values;final Map<String,Integer> attributes;final Set<String> deleted;
		IcProfile(byte[] name,Map<String,byte[][]> values,Map<String,Integer> attributes,Set<String> deleted){this.name=name;this.values=values;this.attributes=attributes;this.deleted=deleted;}
	}
	private final Map<Integer,IcProfile> icProfiles=new LinkedHashMap<Integer,IcProfile>();
	private int icCurrentProfile=1,icNextProfile=2;
	static final int IC_PROFILE_NOT_FOUND=-676,IC_NIL_PROFILE_ID=0;
	private final Map<Integer,Integer> icPerms=new HashMap<Integer,Integer>();
	private int icSeed=1;
	/** PpcCarbon's ICFindPrefHandle (the built-in defaults: user strings, the web helpers), called through its own TVector. */
	private PpcRuntime.Native defaultFind;private int defaultFindVector;

	private void defineInternetConfig(PpcLibraries l){
		defaultFind=l.function("CarbonLib","ICFindPrefHandle");
		l.register(null,"ICBegin",(r,c)->{icPerms.put(arg(0),arg(1)&0xff);ret(0);});
		l.register(null,"ICEnd",(r,c)->{icPerms.remove(arg(0));ret(0);});
		l.register(null,"ICGetPerm",(r,c)->{if(arg(1)!=0)memory.writeByte(arg(1),icPerms.getOrDefault(arg(0),IC_NO_PERM));ret(0);});
		l.register(null,"ICGetSeed",(r,c)->{out(arg(1),icSeed);ret(0);});
		l.register(null,"ICRefreshCaches",(r,c)->ret(0));
		l.register(null,"ICGetConfigName",(r,c)->{if(arg(2)!=0)rt.writePString(arg(2),(arg(1)&0xff)!=0?"HyperZebra Internet Preferences":"HyperZebra");ret(0);});
		l.register(null,"ICGetComponentInstance",(r,c)->{out(arg(1),0);ret(BAD_COMPONENT_INSTANCE);}); // IC "glue": no component
		l.register(null,"ICEditPreferences",(r,c)->ret(FNF_ERR)); // the Internet control panel (the IC application) is not there to launch
		l.register(null,"ICGetPref",(r,c)->{ // (inst, key, *attr, buf, *size)
			String key=icKey(arg(1));if(key==null){ret(PARAM_ERR);return;}
			byte[] v=icValue(key,arg(1));
			if(v==null){out(arg(2),ATTR_NO_CHANGE);out(arg(4),0);ret(IC_PREF_NOT_FOUND);return;}
			out(arg(2),icAttributes.getOrDefault(key,0));
			if(arg(3)==0){out(arg(4),v.length);ret(0);return;}
			int room=arg(4)==0?0:Math.max(0,memory.readLong(arg(4))),n=Math.min(room,v.length);
			memory.load(arg(3),v,0,n);out(arg(4),v.length);ret(n<v.length?IC_TRUNCATED:0);});
		l.register(null,"ICSetPref",(r,c)->{ // (inst, key, attr, buf, size)
			ret(icSet(arg(0),arg(1),arg(2),arg(3)==0?null:memory.readBytes(arg(3),Math.max(0,arg(4)))));});
		l.register(null,"ICSetPrefHandle",(r,c)->{ // (inst, key, attr, prefh)
			int h=arg(3);ret(icSet(arg(0),arg(1),arg(2),h==0?null:memory.readBytes(memory.readLong(h),rt.toolbox("GetHandleSize",h))));});
		l.register(null,"ICFindPrefHandle",(r,c)->{ // (inst, key, *attr, prefh)
			String key=icKey(arg(1));if(key==null||arg(3)==0){ret(PARAM_ERR);return;}
			byte[] v=icValue(key,arg(1));if(v==null){out(arg(2),ATTR_NO_CHANGE);ret(IC_PREF_NOT_FOUND);return;}
			out(arg(2),icAttributes.getOrDefault(key,0));ret(setHandle(arg(3),v));});
		l.register(null,"ICGetPrefHandle",(r,c)->{ // (inst, key, *attr, *prefh): a new handle, empty when there is no such preference
			String key=icKey(arg(1));if(key==null||arg(3)==0){ret(PARAM_ERR);return;}
			byte[] v=icValue(key,arg(1));out(arg(2),v==null?0:icAttributes.getOrDefault(key,0));
			int h=rt.toolbox("NewHandle",v==null?0:v.length);if(h==0){out(arg(3),0);ret(MEM_FULL_ERR);return;}
			if(v!=null)memory.load(memory.readLong(h),v);out(arg(3),h);ret(0);});
		l.register(null,"ICGetDefaultPref",(r,c)->{ // (inst, key, prefH)
			if(icKey(arg(1))==null||arg(2)==0){ret(PARAM_ERR);return;}
			byte[] v=defaultPref(arg(1));ret(v==null?IC_PREF_NOT_FOUND:setHandle(arg(2),v));});
		l.register(null,"ICDeletePref",(r,c)->{
			String key=icKey(arg(1));if(key==null){ret(PARAM_ERR);return;}
			if(icPerms.getOrDefault(arg(0),IC_NO_PERM)==IC_READ_ONLY_PERM){ret(IC_PERM_ERR);return;}
			if(icValue(key,arg(1))==null){ret(IC_PREF_NOT_FOUND);return;}
			icValues.remove(key);icDeleted.add(key);if(icCurrentProfile==1)icFile.delete(StackTextEncoding.ROMAN.decode(rt.pBytes(arg(1))));icSeed++;ret(0);});
		l.register(null,"ICCountPref",(r,c)->{out(arg(1),icKeys().size());ret(0);});
		l.register(null,"ICGetIndPref",(r,c)->{ // (inst, index, Str255 key): the preferences set in this run
			List<byte[]> keys=icKeys();int i=arg(1);if(i<1||i>keys.size()){ret(IC_PREF_NOT_FOUND);return;}
			byte[] k=keys.get(i-1);
			if(arg(2)!=0){memory.writeByte(arg(2),k.length);memory.load(arg(2)+1,k);}ret(0);});
		l.register(null,"ICParseURL",(r,c)->{ // (inst, hint, data, len, *selStart, *selEnd, url)
			if(arg(2)==0||arg(3)<0||arg(6)==0){ret(PARAM_ERR);return;}
			Found f=icFind(arg(1),arg(2),arg(3),arg(4),arg(5));if(f==null){ret(PARAM_ERR);return;}
			out(arg(4),f.start);out(arg(5),f.end);
			if(f.url==null){ret(IC_NO_URL);return;}
			ret(setHandle(arg(6),f.url.getBytes(StandardCharsets.ISO_8859_1)));});
		l.register(null,"ICLaunchURL",(r,c)->{ // (inst, hint, data, len, *selStart, *selEnd): the URL around the selection to the host's browser
			if(arg(2)==0||arg(3)<0){ret(PARAM_ERR);return;}
			Found f=icFind(arg(1),arg(2),arg(3),arg(4),arg(5));if(f==null){ret(PARAM_ERR);return;}
			out(arg(4),f.start);out(arg(5),f.end);
			ret(f.url==null?IC_NO_URL:openInBrowser(f.url));});
		l.register(null,"ICCreateGURLEvent",(r,c)->{ // (inst, helperCreator, urlH, *theEvent)
			int h=arg(2),event=arg(3);if(h==0||event==0){ret(PARAM_ERR);return;}
			byte[] url=memory.readBytes(memory.readLong(h),rt.toolbox("GetHandleSize",h));
			int target=rt.allocate(8,4),sig=rt.allocate(4,4),text=rt.allocate(url.length+1,4);
			try{
				memory.writeLong(sig,arg(1));memory.load(text,url); // the URL copied out of the (movable) handle first
				int e=(short)rt.toolbox("AECreateDesc",TYPE_APPL_SIGNATURE,sig,4,target);
				if(e==0){e=(short)rt.toolbox("AECreateAppleEvent",GURL,GURL,target,-1,0,event); // kAutoGenerateReturnID, kAnyTransactionID
					rt.toolbox("AEDisposeDesc",target);}
				if(e==0){e=(short)rt.toolbox("AEPutParamPtr",event,KEY_DIRECT_OBJECT,TYPE_CHAR,text,url.length);if(e!=0)rt.toolbox("AEDisposeDesc",event);}
				ret(e);
			}finally{memory.free(target);memory.free(sig);memory.free(text);}});
		defineIcProfiles(l);
		l.register(null,"ICSendGURLEvent",(r,c)->{ // (inst, *theEvent): the helper here is the host's browser
			if(arg(1)==0){ret(PARAM_ERR);return;}
			int type=rt.allocate(4,4),size=rt.allocate(4,4),buf=rt.allocate(4096,4);
			try{
				int e=(short)rt.toolbox("AEGetParamPtr",arg(1),KEY_DIRECT_OBJECT,TYPE_CHAR,type,buf,4096,size);
				if(e!=0){ret(e);return;}
				int n=Math.min(4096,memory.readLong(size));
				ret(openInBrowser(new String(memory.readBytes(buf,n),StandardCharsets.ISO_8859_1).trim()));
			}finally{memory.free(type);memory.free(size);memory.free(buf);}});
	}
	private boolean icReadOnly(int inst){return icPerms.getOrDefault(inst,IC_NO_PERM)==IC_READ_ONLY_PERM;}
	/** Makes profile {@code id} the current one: its preference set is the one every IC call sees from now on. */
	private void icSwitchTo(int id){IcProfile p=icProfiles.get(id);icCurrentProfile=id;icValues=p.values;icAttributes=p.attributes;icDeleted=p.deleted;icSeed++;}
	/** A profile name no other profile has: "Profile 2", "Profile 3" ... */
	private byte[] icUniqueName(){
		for(int n=icProfiles.size()+1;;n++){byte[] b=("Profile "+n).getBytes(StandardCharsets.ISO_8859_1);boolean used=false;for(IcProfile p:icProfiles.values())if(java.util.Arrays.equals(p.name,b))used=true;if(!used)return b;}
	}
	/** The profile routines (ICGetCurrentProfile ... ICDeleteProfile): real profiles, each with its own preferences, switched by ICSetCurrentProfile. */
	private void defineIcProfiles(PpcLibraries l){
		if(icProfiles.isEmpty())icProfiles.put(1,new IcProfile("Default".getBytes(StandardCharsets.ISO_8859_1),icValues,icAttributes,icDeleted));
		l.register(null,"ICGetCurrentProfile",(r,c)->{if(arg(1)==0){ret(PARAM_ERR);return;}out(arg(1),icCurrentProfile);ret(0);}); // (inst, *currentID)
		l.register(null,"ICSetCurrentProfile",(r,c)->{int id=arg(1); // (inst, newID)
			if(icReadOnly(arg(0))){ret(IC_PERM_ERR);return;}if(!icProfiles.containsKey(id)){ret(IC_PROFILE_NOT_FOUND);return;}
			if(id!=icCurrentProfile)icSwitchTo(id);ret(0);});
		l.register(null,"ICCountProfiles",(r,c)->{if(arg(1)==0){ret(PARAM_ERR);return;}out(arg(1),icProfiles.size());ret(0);}); // (inst, long *count)
		l.register(null,"ICGetIndProfile",(r,c)->{int i=arg(1);out(arg(2),IC_NIL_PROFILE_ID); // (inst, index (1-based), *thisID)
			if(i<1||arg(2)==0){ret(PARAM_ERR);return;}if(i>icProfiles.size()){ret(IC_PROFILE_NOT_FOUND);return;}
			out(arg(2),new ArrayList<Integer>(icProfiles.keySet()).get(i-1));ret(0);});
		l.register(null,"ICGetProfileName",(r,c)->{IcProfile p=icProfiles.get(arg(1));int name=arg(2); // (inst, thisID, Str255 name)
			if(name==0){ret(PARAM_ERR);return;}if(p==null){memory.writeByte(name,0);ret(IC_PROFILE_NOT_FOUND);return;}
			memory.writeByte(name,p.name.length);memory.load(name+1,p.name);ret(0);});
		l.register(null,"ICSetProfileName",(r,c)->{IcProfile p=icProfiles.get(arg(1)); // (inst, thisID, ConstStr255Param name): names need not be unique
			if(arg(2)==0){ret(PARAM_ERR);return;}if(icReadOnly(arg(0))){ret(IC_PERM_ERR);return;}if(p==null){ret(IC_PROFILE_NOT_FOUND);return;}
			p.name=rt.pBytes(arg(2));icSeed++;ret(0);});
		l.register(null,"ICAddProfile",(r,c)->{int proto=arg(1),newId=arg(2);out(newId,IC_NIL_PROFILE_ID); // (inst, prototypeID, *newID): kICNilProfileID = the defaults, else a copy
			if(newId==0){ret(PARAM_ERR);return;}if(icReadOnly(arg(0))){ret(IC_PERM_ERR);return;}
			IcProfile from=proto==IC_NIL_PROFILE_ID?null:icProfiles.get(proto);if(proto!=IC_NIL_PROFILE_ID&&from==null){ret(IC_PROFILE_NOT_FOUND);return;}
			Map<String,byte[][]> values=new LinkedHashMap<String,byte[][]>();Map<String,Integer> attributes=new HashMap<String,Integer>();Set<String> deleted=new HashSet<String>();
			if(from!=null){for(Map.Entry<String,byte[][]> e:from.values.entrySet())values.put(e.getKey(),new byte[][]{e.getValue()[0].clone(),e.getValue()[1].clone()});attributes.putAll(from.attributes);deleted.addAll(from.deleted);}
			int id=icNextProfile++;icProfiles.put(id,new IcProfile(icUniqueName(),values,attributes,deleted));out(newId,id);icSeed++;ret(0);}); // not made current
		l.register(null,"ICDeleteProfile",(r,c)->{int id=arg(1); // (inst, thisID): neither the current profile nor the last one
			if(icReadOnly(arg(0))){ret(IC_PERM_ERR);return;}if(!icProfiles.containsKey(id)){ret(IC_PROFILE_NOT_FOUND);return;}
			if(id==icCurrentProfile||icProfiles.size()==1){ret(PARAM_ERR);return;}
			icProfiles.remove(id);icSeed++;ret(0);});
	}
	/** A preference key (Pascal string) as the map key; null for the empty key. */
	private String icKey(int p) throws M68kCpuException {
		if(p==0)return null;byte[] k=rt.pBytes(p);if(k.length==0)return null;
		return new String(k,StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
	}
	/** The Internet Preferences file (PpcInternetConfig), which the first profile reads through and writes to. */
	private final PpcInternetConfig icFile;
	/** The preference keys there are: the file's (first profile) and the ones set in this run, less the deleted ones. */
	private List<byte[]> icKeys(){
		Map<String,byte[]> keys=new LinkedHashMap<String,byte[]>();
		if(icCurrentProfile==1)for(String k:icFile.keys()){String low=k.toLowerCase(java.util.Locale.ROOT);if(!icDeleted.contains(low))keys.put(low,StackTextEncoding.ROMAN.encodeReplacing(k));}
		for(Map.Entry<String,byte[][]> e:icValues.entrySet())keys.put(e.getKey(),e.getValue()[0]);
		return new ArrayList<byte[]>(keys.values());
	}
	private byte[] icValue(String key,int keyPtr) throws M68kException {
		if(icDeleted.contains(key))return null;
		byte[][] v=icValues.get(key);if(v!=null)return v[1];
		if(icCurrentProfile!=1){byte[] d=PpcInternetConfig.defaults(StackTextEncoding.ROMAN.decode(rt.pBytes(keyPtr)));return d==null?null:d.clone();} // other profiles start empty: the Internet Preferences file is the first one's
		return defaultPref(keyPtr);
	}
	private int icSet(int inst,int keyPtr,int attr,byte[] value) throws M68kException {
		String key=icKey(keyPtr);if(key==null)return PARAM_ERR;
		if(icPerms.getOrDefault(inst,IC_NO_PERM)==IC_READ_ONLY_PERM)return IC_PERM_ERR;
		int current=icAttributes.getOrDefault(key,0),next=attr==ATTR_NO_CHANGE?current:attr;
		if(value!=null&&(current&ATTR_LOCKED)!=0&&(next&ATTR_LOCKED)!=0)return IC_PERM_ERR;
		if(value!=null){icValues.put(key,new byte[][]{rt.pBytes(keyPtr),value});icDeleted.remove(key);}
		if(attr!=ATTR_NO_CHANGE)icAttributes.put(key,attr);
		// the first profile is the Internet Preferences file's: what is set there stays for the next run and for other programs
		if(icCurrentProfile==1&&value!=null)icFile.set(StackTextEncoding.ROMAN.decode(rt.pBytes(keyPtr)),attr,value);
		icSeed++;return NO_ERR;
	}
	/** The built-in value of a preference (PpcCarbon's ICFindPrefHandle), or null. */
	private byte[] defaultPref(int keyPtr) throws M68kException {
		if(defaultFind==null)return null;
		if(defaultFindVector==0)defaultFindVector=rt.nativeVector("ICFindPrefHandle (defaults)",defaultFind);
		int h=rt.toolbox("NewHandle",0),attr=rt.allocate(4,4);
		try{
			if(h==0||rt.cpu.call(defaultFindVector,0,keyPtr,attr,h)!=0)return null;
			return memory.readBytes(memory.readLong(h),rt.toolbox("GetHandleSize",h));
		}finally{if(h!=0)rt.trap(0xa023,0,h,0);memory.free(attr);}
	}
	private int setHandle(int h,byte[] v) throws M68kException {
		rt.toolbox("SetHandleSize",h,v.length);if(rt.toolbox("GetHandleSize",h)!=v.length)return MEM_FULL_ERR;
		if(v.length>0)memory.load(memory.readLong(h),v);return NO_ERR;
	}
	private int openInBrowser(String url){
		try{java.net.URI uri=new java.net.URI(url);
			if(uri.getScheme()==null||!Sandbox68k.allowOther(rt.toolbox.name,Sandbox68k.OPEN_URL,url))return IC_PREF_NOT_FOUND;
			String failed=UiHost.get().browseUrl(uri);return failed==null||failed.isEmpty()?NO_ERR:IC_PREF_NOT_FOUND;}
		catch(Exception e){return IC_PREF_NOT_FOUND;}
	}

	/** A URL found in text: its bounds (angle brackets included) and the URL, null when the text there is not one. */
	static final class Found {int start,end;String url;}
	private Found icFind(int hintPtr,int data,int len,int selStartPtr,int selEndPtr) throws M68kCpuException {
		int s=selStartPtr==0?0:memory.readLong(selStartPtr),e=selEndPtr==0?s:memory.readLong(selEndPtr);
		if(s<0||e<s||e>len)return null;
		String hint=hintPtr==0?"":new String(rt.pBytes(hintPtr),StandardCharsets.ISO_8859_1);
		return findUrl(memory.readBytes(data,len),s,e,hint);
	}
	private static boolean delimiter(byte b){int c=b&0xff;return c<=0x20||c>=0x7f||c=='<'||c=='>'||c=='"';}
	private static boolean space(byte b){int c=b&0xff;return c<=0x20;}
	/**
	 * Internet Config's URL finding: a selection is the URL (angle brackets and "URL:" dropped, line breaks inside brackets
	 * removed; the first URL-looking word when it holds several words); an insertion point inside "&lt;...&gt;" takes the
	 * bracketed text, otherwise the run of URL characters around it, without trailing punctuation. Text without a scheme is a
	 * URL only as "name@address" with a hint ("mailto" makes "mailto:name@address").
	 */
	static Found findUrl(byte[] t,int selStart,int selEnd,String hint){
		Found f=new Found();int s=selStart,e=selEnd;
		if(s<e){
			while(s<e&&space(t[s]))s++;while(e>s&&space(t[e-1]))e--;
			if(!(e-s>=2&&t[s]=='<'&&t[e-1]=='>')){ // several words selected: the first that is a URL
				for(int i=s;i<e;){while(i<e&&delimiter(t[i]))i++;int j=i;while(j<e&&!delimiter(t[j]))j++;
					int[] b=trim(t,i,j);if(b[0]<b[1]&&url(new String(t,b[0],b[1]-b[0],StandardCharsets.ISO_8859_1),hint)!=null){s=b[0];e=b[1];break;}i=j;}
			}
		}else{
			int lt=-1,gt=-1;
			if(s<t.length&&t[s]=='<')lt=s;else for(int i=s-1;i>=0;i--){if(t[i]=='<'){lt=i;break;}if(t[i]=='>')break;}
			if(lt>=0)for(int i=Math.max(s,lt+1);i<t.length;i++){if(t[i]=='>'){gt=i;break;}if(t[i]=='<')break;}
			if(lt>=0&&gt>lt&&url(clean(t,lt,gt+1),hint)!=null){s=lt;e=gt+1;}
			else{while(s>0&&!delimiter(t[s-1]))s--;while(e<t.length&&!delimiter(t[e]))e++;int[] b=trim(t,s,e);s=b[0];e=b[1];}
		}
		f.start=s;f.end=e;f.url=s<e?url(clean(t,s,e),hint):null;
		return f;
	}
	/** Without leading brackets/quotes and trailing punctuation. */
	private static int[] trim(byte[] t,int s,int e){
		while(e>s&&".,;:!?)]}'".indexOf(t[e-1])>=0)e--;
		while(s<e&&"([{'".indexOf(t[s])>=0)s++;
		return new int[]{s,e};
	}
	/** The text of a URL: angle brackets, "URL:" and white space dropped. */
	private static String clean(byte[] t,int s,int e){
		if(e-s>=2&&t[s]=='<'&&t[e-1]=='>'){s++;e--;}
		StringBuilder sb=new StringBuilder();for(int i=s;i<e;i++)if(!space(t[i]))sb.append((char)(t[i]&0xff));
		String u=sb.toString();if(u.regionMatches(true,0,"URL:",0,4))u=u.substring(4);
		return u;
	}
	/** {@code text} as a URL: with a scheme, or name@address given a hint; null otherwise. */
	private static String url(String text,String hint){
		if(text.matches("[A-Za-z][A-Za-z0-9+.-]*:.+"))return text;
		int at=text.indexOf('@');
		if(!hint.isEmpty()&&at>0&&at<text.length()-1&&text.indexOf('@',at+1)<0)return hint+":"+text;
		return null;
	}
}
