/** The Menu Manager's side of a menu a host tracks itself inside the program's MenuSelect (VmHost.trackMenuBar): on the
 *  program's thread, between two looks at the pointer. */
interface MenuTracker68k {
	/** The pointer is on the title of menu menuId: the title is hilited, MBarHook and the program's menu bar definition run, and
	 *  the host has the menus as they are now (setMenuBar); false: the hook keeps the menu shut */
	boolean opening(int menuId) throws M68kException;
	/** Nothing to do for a moment while a menu is open: MenuHook and the interrupt-time work (VBL tasks, sound) go on */
	void idle() throws M68kException;
}
