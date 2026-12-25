import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The menus of a classic program in the player (ClassicVmHost): the menu bar's, their submenus and pop-ups, drawn on the
 * page's canvas and tracked as the Menu Manager does - inside the program's own MenuSelect or PopUpMenuSelect, on its
 * thread. While a menu is open the player's input is the menus' ({@link #press}, {@link #key} only note it), the screen and
 * the sound go on (ClassicPlayer.park) and the VM does its interrupt-time work (MenuTracker68k.idle).
 *
 * The button held on a title opens the menu and letting it go on an item chooses that one, as on every Mac; a quick click
 * leaves the menu open for the next click, as Mac OS 8's do - which is also what a tap on a touch screen needs. The arrow
 * keys, Return and Escape work too.
 */
final class ClassicMenus {
	static final String FONT = "Chicago";
	static final int FONT_SIZE = 12, ROW = 16, SEPARATOR = 8, MARK = 16, MIN_WIDTH = 60;
	private static final long STICKY_NANOS = 400_000_000L, LEAVE_NANOS = 300_000_000L, SCROLL_NANOS = 50_000_000L;
	private final ClassicVmHost host;
	private final ClassicPlayer player;
	ClassicMenus(ClassicVmHost host, ClassicPlayer player) { this.host = host; this.player = player; }

	/** One open list: a menu of the bar, a submenu or a pop-up */
	private static final class Open {
		final MenuModel68k menu;
		/** The top of each item in the list (the last: its whole height), without the frame's line */
		final int[] top;
		/** On the screen, the frame's line included; scroll: how much of the list is above the part shown */
		int left, y, width, scroll;
		/** The item under the pointer (from 1; 0: none), the item of the list before it opens from */
		int over, from;
		/** A menu the program's MDEF drew, and what it answers for a point (null: a text menu, or a picture whose items are known) */
		HzImage picture; LiveMenu68k live; java.awt.image.BufferedImage pictureOf;
		HzImage[] icons;
		Open(MenuModel68k menu, int[] top) { this.menu = menu; this.top = top; }
		int full() { return top[top.length - 1]; }
		int height(int screen) { return Math.max(2, Math.min(screen - y, full() + 2 - scroll)); }
	}
	/** The lists open now, the first one's submenus after it */
	private final ArrayList<Open> open = new ArrayList<Open>();
	private boolean tracking, bar, done, sticky, down, choosing;
	/** The title whose menu is open (-1: none), the result, the last press that opened a menu, where the pointer was */
	private int title = -1, result, lastX, lastY, startX, startY;
	private long openedAt, leaveAt, scrolledAt;
	private MenuTracker68k vm;
	/** The input that came while the lists are open: {1 press, 2 release, x, y} and {3, key code, character, modifiers} */
	private final ArrayDeque<int[]> input = new ArrayDeque<int[]>();

	boolean tracking() { return tracking; }
	/** The title drawn as pressed */
	int title() { return tracking && bar ? title : -1; }
	void press(boolean pressed, int x, int y) { input.add(new int[] {pressed ? 1 : 2, x, y, 0}); }
	void key(int what, int keyCode, int charCode, int modifiers) { if (what != 4) input.add(new int[] {3, keyCode, charCode, modifiers}); }

	// ---- the two ways in

	/** MenuSelect: (menu ID << 16) | item, 0 when nothing was chosen */
	int bar(int x, int y, MenuTracker68k tracker) throws M68kException {
		if (tracking) return 0;
		begin(true, x, y, tracker);
		try { enter(host.titleAt(x)); run(); }
		finally { end(); }
		return result;
	}

	/** PopUpMenuSelect: item `item` of the menu with its top left at (left, top); the item chosen, or a submenu's (its ID << 16) | item */
	int popUp(MenuModel68k m, int left, int top, int item) {
		if (tracking || m == null) return 0;
		begin(false, host.mouseLocation().x, host.mouseLocation().y, null);
		try {
			Open o = list(m);
			o.left = left - 1;
			o.y = top - 1 - (item > 0 && item < o.top.length && m.image == null ? o.top[item - 1] : 0);
			place(o);
			open.add(o);
			hover(startX, startY);
			run();
		}
		catch (M68kException e) { throw Toolbox68k.wrap(e); }
		finally { end(); }
		return result;
	}

	/** A pop-up its MDEF draws while it is up (a palette): the item chosen */
	int popUpLive(java.awt.image.BufferedImage image, LiveMenu68k live, int left, int top) {
		if (tracking || image == null) return 0;
		begin(false, host.mouseLocation().x, host.mouseLocation().y, null);
		try {
			Open o = new Open(new MenuModel68k(0, "", true), new int[] {0, image.getHeight()});
			o.width = image.getWidth() + 2; o.picture = ClassicVmHost.picture(image); o.pictureOf = image; o.live = live;
			o.left = left - 1; o.y = top - 1;
			place(o);
			open.add(o);
			hover(startX, startY);
			run();
		}
		catch (M68kException e) { throw Toolbox68k.wrap(e); }
		finally { end(); }
		return result;
	}

	private void begin(boolean bar, int x, int y, MenuTracker68k tracker) {
		tracking = true; this.bar = bar; vm = tracker;
		done = sticky = choosing = false; down = player.host.mouseIsDown();
		title = -1; result = 0; startX = lastX = x; startY = lastY = y;
		openedAt = player.host.nanoTime(); leaveAt = scrolledAt = 0;
		input.clear(); open.clear();
		host.menusChanged();
	}
	private void end() {
		boolean held = player.host.mouseIsDown();
		tracking = false; vm = null; title = -1; open.clear(); input.clear();
		host.menusClosed(held);
	}

	/** Until something is chosen or the menus are closed */
	private void run() throws M68kException {
		// let go before the menu came up (the program was busy, or a tap): the menu stays for the next click
		if (!down) sticky = true;
		if (sticky && bar && title < 0) return;
		while (!done) {
			player.park(16_000_000L);
			for (int[] e; !done && (e = input.poll()) != null; ) {
				if (e[0] == 3) { typed(e[1], e[2], e[3]); continue; }
				if (e[0] == 1) pressed(e[1], e[2]); else released(e[1], e[2]);
			}
			if (done) break;
			int x = host.mouseLocation().x, y = host.mouseLocation().y;
			if (x != lastX || y != lastY) { hover(x, y); lastX = x; lastY = y; }
			else if (leaveAt != 0 && player.host.nanoTime() >= leaveAt) hover(x, y);
			scrollUnderPointer(x, y);
			if (vm != null) vm.idle(); else host.serviceWhileBlocked();
		}
	}

	// ---- the pointer and the keys

	private void pressed(int x, int y) throws M68kException {
		down = true; startX = x; startY = y;
		hover(x, y); lastX = x; lastY = y;
		Open o = at(x, y);
		if (o != null) { choosing = true; return; }
		int t = bar && y < host.barHeight() ? host.titleAt(x) : -1;
		if (t < 0 || t == title && sticky) { done = true; return; } // (its own title again, or elsewhere: closed)
		sticky = false; openedAt = player.host.nanoTime();
		enter(t);
	}
	private void released(int x, int y) throws M68kException {
		down = false;
		hover(x, y); lastX = x; lastY = y;
		Open o = at(x, y);
		boolean quick = !choosing && player.host.nanoTime() - openedAt < STICKY_NANOS && Math.abs(x - startX) < 6 && Math.abs(y - startY) < 6;
		choosing = false;
		if (quick) { sticky = true; return; }
		if (o == null) { done = true; return; }
		if (arrow(o, y) != 0) { sticky = true; return; }
		int item = o.over;
		if (o.live != null) { result = item; done = true; return; }
		if (item > 0 && o.menu.image == null && o.menu.items.get(item - 1).submenu != null) { sticky = true; return; } // (its submenu is open: the click after this one)
		if (item <= 0) { done = !sticky; return; }
		choose(o, item);
	}
	private void choose(Open o, int item) {
		done = true;
		if (o.menu.image != null && item == TEAR_OFF) { host.tearOff(o.menu.id); return; }
		int number = item + o.menu.itemBase;
		result = bar || open.indexOf(o) > 0 ? o.menu.id << 16 | number & 0xFFFF : number;
	}
	private void typed(int code, int ch, int modifiers) throws M68kException {
		if (code == 53 || ch == '.' && (modifiers & 0x100) != 0) { done = true; return; } // Escape, Command-period
		if (open.isEmpty() || open.get(0).live != null) return;
		sticky = true;
		Open o = open.get(open.size() - 1);
		switch (code) {
			case 125: case 126: step(o, code == 125 ? 1 : -1); break; // down, up
			case 124: { // right: the submenu, else the next menu of the bar
				Open within = o.over > 0 || open.size() < 2 ? o : open.get(open.size() - 2);
				if (o.over > 0 && submenu(o, o.over) != null) { openSubmenu(o, o.over); if (open.get(open.size() - 1) != o) step(open.get(open.size() - 1), 1); }
				else if (o.over == 0 && within != o) step(o, 1);
				else if (bar && title >= 0) enter((title + 1) % Math.max(1, host.menuCount()));
				break;
			}
			case 123: // left: out of the submenu, else the menu before
				if (open.size() > 1) { open.remove(open.size() - 1); host.menusChanged(); }
				else if (bar && title >= 0) enter((title + host.menuCount() - 1) % Math.max(1, host.menuCount()));
				break;
			case 36: case 76: case 49: // Return, Enter, the space bar
				if (o.over <= 0) break;
				if (submenu(o, o.over) != null) { openSubmenu(o, o.over); step(open.get(open.size() - 1), 1); } else choose(o, o.over);
				break;
			default: break;
		}
	}
	/** The next item (or the one before) that can be chosen */
	private void step(Open o, int by) {
		int n = o.menu.image != null ? 0 : o.menu.items.size();
		int at = o.over;
		for (int i = 0; i < n; i++) {
			at += by;
			if (at < 1) at = n; else if (at > n) at = 1;
			if (enabled(o, at)) { o.over = at; show(o, at); host.menusChanged(); return; }
		}
	}
	/** Scrolls the list until item is in the part shown */
	private void show(Open o, int item) {
		int screen = player.height;
		while (o.top[item - 1] < o.scroll + (o.scroll > 0 ? ROW : 0) && o.scroll > 0) o.scroll = Math.max(0, o.scroll - ROW);
		while (o.top[item] > o.scroll + o.height(screen) - 2 - (below(o) ? ROW : 0) && below(o)) o.scroll += ROW;
	}

	private void hover(int x, int y) throws M68kException {
		if (bar && y < host.barHeight()) {
			int t = host.titleAt(x);
			if (t >= 0 && t != title && (down || sticky)) { enter(t); return; }
		}
		int level = -1;
		for (int i = open.size() - 1; i >= 0 && level < 0; i--) if (contains(open.get(i), x, y)) level = i;
		if (level < 0) { // off the lists: nothing under the pointer in the last one (a submenu stays open)
			if (!open.isEmpty()) over(open.get(open.size() - 1), 0, x, y);
			return;
		}
		Open o = open.get(level);
		int item = itemAt(o, x, y);
		if (open.size() > level + 1) {
			Open sub = open.get(level + 1);
			if (item == sub.from) { leaveAt = 0; while (open.size() > level + 2) close(); over(sub, 0, x, y); if (o.over != item) { o.over = item; host.menusChanged(); } return; }
			// on its way to the submenu across the items beside it: the submenu stays a moment
			long now = player.host.nanoTime();
			boolean towards = sub.left > o.left ? x > lastX : x < lastX;
			if (towards) { leaveAt = now + LEAVE_NANOS; return; }
			if (leaveAt != 0 && now < leaveAt) return;
			leaveAt = 0;
			while (open.size() > level + 1) close();
		}
		over(o, item, x, y);
		if (item > 0 && submenu(o, item) != null) openSubmenu(o, item);
	}
	private void close() { open.remove(open.size() - 1); host.menusChanged(); }
	private void over(Open o, int item, int x, int y) throws M68kException {
		if (o.live != null) { // its MDEF answers for the point, and draws its own hilite
			boolean in = contains(o, x, y);
			item = o.live.choose(in ? x - o.left - 1 : -1, in ? y - o.y - 1 : -1);
			java.awt.image.BufferedImage now = o.live.image();
			if (now != null && now != o.pictureOf) { o.pictureOf = now; o.picture = ClassicVmHost.picture(now); host.menusChanged(); }
			if (!in) item = 0;
		}
		if (o.over != item) { o.over = item; host.menusChanged(); }
	}
	private void scrollUnderPointer(int x, int y) {
		if (open.isEmpty()) return;
		Open o = open.get(open.size() - 1);
		if (!contains(o, x, y)) return;
		int d = arrow(o, y);
		if (d == 0) return;
		long now = player.host.nanoTime();
		if (now - scrolledAt < SCROLL_NANOS) return;
		scrolledAt = now;
		o.scroll = Math.max(0, d < 0 ? o.scroll - ROW : Math.min(o.scroll + ROW, o.full() + 2 - (player.height - o.y)));
		host.menusChanged();
	}

	// ---- opening

	/** The pointer is on a title (or on none): its menu opens */
	private void enter(int index) throws M68kException {
		if (index == title && !open.isEmpty()) return;
		open.clear(); title = -1; leaveAt = 0; host.menusChanged();
		MenuModel68k m = host.menuAt(index);
		if (m == null) return;
		title = index;
		if (vm != null && !vm.opening(m.id)) return;
		// the program may have changed the menu, or the bar, on the way (its MBarHook)
		int now = host.indexOfMenu(m.id);
		if (now < 0) { title = -1; return; }
		title = now; m = host.menuAt(now);
		Open o = list(m);
		o.left = host.titleX(now); o.y = Math.max(0, host.barHeight() - 1);
		place(o);
		open.add(o);
	}
	private static MenuModel68k submenu(Open o, int item) {
		if (o.menu.image != null || item < 1 || item > o.menu.items.size()) return null;
		return enabled(o, item) ? o.menu.items.get(item - 1).submenu : null;
	}
	private void openSubmenu(Open o, int item) {
		int level = open.indexOf(o);
		if (open.size() > level + 1 && open.get(level + 1).from == item) return;
		while (open.size() > level + 1) close();
		MenuModel68k m = submenu(o, item);
		if (m == null || open.size() > 5) return;
		Open s = list(m);
		s.from = item;
		s.left = o.left + o.width - 2;
		if (s.left + s.width > player.width) s.left = Math.max(0, o.left - s.width + 2);
		s.y = o.y + o.top[item - 1] - o.scroll;
		int bottom = s.y + s.full() + 2;
		if (bottom > player.height) s.y = Math.max(host.barHeight(), s.y - (bottom - player.height));
		place(s);
		open.add(s);
		host.menusChanged();
	}
	/** Keeps a list on the screen: sideways by moving it, above the top by scrolling it (the item wanted stays where it was asked) */
	private void place(Open o) {
		o.left = Math.max(0, Math.min(o.left, player.width - o.width - 1));
		int min = bar ? Math.max(0, host.barHeight() - 1) : 0;
		if (o.y < min) { if (o.menu.image == null && o.live == null) o.scroll = min - o.y; o.y = min; }
		if (o.live != null || o.menu.image != null) o.y = Math.max(min, Math.min(o.y, player.height - o.full() - 3));
		else if (o.y > player.height - 3 * ROW) o.y = Math.max(min, player.height - Math.min(player.height - min, o.full() + 2)); // (below the screen: hardly anything would show)
	}
	/** The item standing for tearing a picture menu off (MenuModel68k.tearOff): a row under the picture */
	private static final int TEAR_OFF = 0x7FFF;
	private Open list(MenuModel68k m) {
		Gfx g = host.measure();
		if (m.image != null && m.pictureItems != null) {
			Open o = new Open(m, new int[] {0, m.image.getHeight() + (m.tearOff == null ? 0 : ROW)});
			o.width = m.image.getWidth() + 2; o.picture = ClassicVmHost.picture(m.image);
			if (m.tearOff != null && g != null) { g.setFont(FONT, FONT_SIZE, 0); o.width = Math.max(o.width, g.textWidth(m.tearOff) + 14); }
			return o;
		}
		int n = m.items.size(), size = size(m), row = size + 4, w = MIN_WIDTH, keys = 0;
		int[] top = new int[n + 1];
		HzImage[] icons = new HzImage[n];
		for (int i = 0; i < n; i++) {
			ItemModel68k it = m.items.get(i);
			int h = it.separator ? SEPARATOR : row;
			if (it.icon != null && !it.separator) { icons[i] = ClassicVmHost.picture(it.icon); h = Math.max(h, icons[i].height + 4); }
			top[i + 1] = top[i] + h;
			if (it.separator || g == null) continue;
			g.setFont(FONT, size, it.style & 3);
			w = Math.max(w, MARK + (icons[i] == null ? 0 : icons[i].width + 4) + g.textWidth(text(it)));
			g.setFont(FONT, size, 0);
			keys = Math.max(keys, it.submenu != null ? 16 : it.command != 0 ? g.textWidth(key(it)) + 12 : 0);
		}
		Open o = new Open(m, top);
		o.width = w + keys + 12; o.icons = icons;
		return o;
	}
	private static int size(MenuModel68k m) { return m.fontSize > 0 ? Math.max(7, Math.min(48, m.fontSize)) : FONT_SIZE; }
	private static String text(ItemModel68k it) { return it.text == null ? "" : it.text; }
	/** The command key with its modifiers (SetMenuItemModifiers: shift 1, option 2, control 4, no Command 8) */
	private static String key(ItemModel68k it) {
		int m = it.modifiers;
		return ((m & 4) != 0 ? "⌃" : "") + ((m & 2) != 0 ? "⌥" : "") + ((m & 1) != 0 ? "⇧" : "") + ((m & 8) != 0 ? "" : "⌘") + it.command;
	}

	// ---- what is where

	private boolean contains(Open o, int x, int y) { return x >= o.left && x < o.left + o.width && y >= o.y && y < o.y + o.height(player.height); }
	private Open at(int x, int y) { for (int i = open.size() - 1; i >= 0; i--) if (contains(open.get(i), x, y)) return open.get(i); return null; }
	private boolean below(Open o) { return o.full() + 2 - o.scroll > player.height - o.y; }
	/** -1 on the row that scrolls up, 1 on the one that scrolls down, else 0 */
	private int arrow(Open o, int y) {
		if (o.picture != null) return 0;
		if (o.scroll > 0 && y < o.y + 1 + ROW) return -1;
		return below(o) && y >= o.y + o.height(player.height) - 1 - ROW ? 1 : 0;
	}
	private static boolean enabled(Open o, int item) {
		ItemModel68k it = o.menu.items.get(item - 1);
		return !it.separator && it.enabled && o.menu.enabled;
	}
	private int itemAt(Open o, int x, int y) {
		int v = y - o.y - 1 + o.scroll, h = x - o.left - 1;
		if (o.live != null) return o.over;
		if (o.menu.image != null) {
			if (o.menu.tearOff != null && v >= o.menu.image.getHeight()) return TEAR_OFF;
			if (o.menu.enabled) for (int[] r : o.menu.pictureItems) if (v >= r[1] && h >= r[2] && v < r[3] && h < r[4]) return r[0];
			return 0;
		}
		if (arrow(o, y) != 0) return 0;
		for (int i = 1; i < o.top.length; i++) if (v < o.top[i]) return v >= o.top[i - 1] && enabled(o, i) ? i : 0;
		return 0;
	}

	// ---- drawing

	void draw(Gfx g) { for (Open o : open) draw(g, o); }
	private void draw(Gfx g, Open o) {
		int h = o.height(player.height), black = 0xFF000000, white = 0xFFFFFFFF, grey = 0xFF888888;
		g.setColor(black); g.fillRect(o.left + 2, o.y + 2, o.width, h);
		g.setColor(white); g.fillRect(o.left, o.y, o.width, h);
		g.setColor(black); g.drawRect(o.left, o.y, o.width - 1, h - 1);
		int x0 = o.left + 1, y0 = o.y + 1, inner = o.width - 2;
		g.save();
		g.clip(x0, y0, inner, h - 2);
		if (o.picture != null) {
			g.drawImage(o.picture, x0, y0);
			if (o.menu.image != null) {
				for (int[] r : o.menu.pictureItems) if (r[0] == o.over) g.invertRect(x0 + r[2], y0 + r[1], r[4] - r[2], r[3] - r[1]);
				if (o.menu.tearOff != null) {
					int y = y0 + o.menu.image.getHeight();
					if (o.over == TEAR_OFF) { g.setColor(black); g.fillRect(x0, y, inner, ROW); }
					g.setFont(FONT, FONT_SIZE, 0); g.setColor(o.over == TEAR_OFF ? white : black);
					g.drawText(o.menu.tearOff, x0 + 6, y + (ROW + g.ascent() - g.descent()) / 2);
				}
			}
			g.restore();
			return;
		}
		int size = size(o.menu);
		for (int i = 0; i < o.menu.items.size(); i++) {
			ItemModel68k it = o.menu.items.get(i);
			int y = y0 + o.top[i] - o.scroll, ih = o.top[i + 1] - o.top[i];
			if (y + ih <= y0 || y >= y0 + h) continue;
			if (it.separator) { g.setColor(grey); g.fillRect(x0, y + ih / 2 - 1, inner, 1); continue; }
			boolean on = it.enabled && o.menu.enabled, hi = i + 1 == o.over && on;
			if (hi) { g.setColor(black); g.fillRect(x0, y, inner, ih); }
			int ink = hi ? white : on ? black : grey;
			g.setColor(ink); g.setFont(FONT, size, 0);
			int base = y + (ih + g.ascent() - g.descent()) / 2;
			String mark = it.markText != null ? it.markText : it.checked ? "✓" : "";
			if (!mark.isEmpty() && it.submenu == null) g.drawText(mark, x0 + 3, base);
			if (it.submenu != null) { int ax = x0 + inner - 12, ay = y + ih / 2; for (int k = 0; k < 5; k++) g.fillRect(ax + k, ay - 4 + k, 1, 9 - 2 * k); }
			else if (it.command != 0) { String k = key(it); g.drawText(k, x0 + inner - 8 - g.textWidth(k), base); }
			int x = x0 + MARK;
			HzImage icon = o.icons == null ? null : o.icons[i];
			if (icon != null) { g.drawImage(icon, x, y + (ih - icon.height) / 2); x += icon.width + 4; g.setColor(ink); }
			g.setFont(FONT, size, it.style & 3);
			g.drawText(text(it), x, base);
			if ((it.style & 4) != 0) g.fillRect(x, base + 1, g.textWidth(text(it)), 1);
		}
		if (o.scroll > 0) arrowRow(g, x0, y0, inner, true);
		if (below(o)) arrowRow(g, x0, y0 + h - 2 - ROW, inner, false);
		g.restore();
	}
	private static void arrowRow(Gfx g, int x, int y, int w, boolean up) {
		g.setColor(0xFFFFFFFF); g.fillRect(x, y, w, ROW);
		g.setColor(0xFF000000);
		int cx = x + w / 2;
		for (int k = 0; k < 6; k++) g.fillRect(cx - k, y + 5 + (up ? k : 5 - k), 2 * k + 1, 1);
	}
	/** The lists open now (tests) */
	List<MenuModel68k> openMenus() { List<MenuModel68k> l = new ArrayList<MenuModel68k>(); for (Open o : open) l.add(o.menu); return l; }
	/** Where an item of the last list open is on the screen: its middle (tests) */
	int[] itemPlace(int item) {
		Open o = open.get(open.size() - 1);
		return new int[] {o.left + o.width / 2, o.y + 1 + (o.top[item - 1] + o.top[item]) / 2 - o.scroll};
	}
}
