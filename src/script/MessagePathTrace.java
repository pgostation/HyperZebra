import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

/**
 * The handlers each message ran as it went along its path, for the Script Editor's "As run" message path: one event per
 * message sent from outside any handler (a click, openCard, a message box line), with every handler that took it in turn
 * and whether that handler passed it on. Messages sent from inside a handler are not events of their own. Written on the
 * script thread (TTalk.ReceiveMessage via UiHost.handlerRan), read on the EDT.
 */
final class MessagePathTrace {
	private MessagePathTrace(){}

	/** A handler that ran: ret 1 passed the message on, 0 ended it, below 0 an error stopped it */
	static final class Visit {
		/** whose handler ran: the object, or the behavior definition (OBehavior) it has */
		final OObject object;
		/** for a behavior's handler, the object it ran for (me); otherwise null */
		final OObject self;
		final int ret;
		Visit(OObject object, int ret){ this(object, null, ret); }
		Visit(OObject object, OObject self, int ret){ this.object = object; this.self = self; this.ret = ret; }
	}

	static final class Event {
		final int serial;
		final String message;
		final boolean function;
		final OObject target;
		final long time;
		final ArrayList<Visit> visits = new ArrayList<Visit>();
		Event(int serial, String message, boolean function, OObject target, long time){
			this.serial = serial;
			this.message = message;
			this.function = function;
			this.target = target;
			this.time = time;
		}
	}

	static final int MAX_EVENTS = 50;
	/** Sent many times a second: they would push every other event out */
	private static final Set<String> NOISY = Set.of("idle", "mousewithin", "mousestilldown");
	private static final ArrayDeque<Event> events = new ArrayDeque<Event>();
	private static volatile int version;
	/** Told on the EDT (coalesced) after events change */
	static volatile Runnable listener;
	private static volatile boolean notifyPending;

	/** A handler for message ran on object; serial tells one message's path from the next (TTalk.dispatchSerial) */
	static void handlerRan(int serial, String message, OObject object, OObject target, boolean function, int ret){
		handlerRan(serial, message, object, null, target, function, ret);
	}

	/** The same for a behavior's handler: object is the definition, self the object it ran for */
	static void handlerRan(int serial, String message, OObject object, OObject self, OObject target, boolean function, int ret){
		if(message==null || object==null || NOISY.contains(message.toLowerCase(Locale.ROOT))) return;
		synchronized(events){
			Event last = events.peekLast();
			if(last==null || last.serial!=serial || !last.message.equalsIgnoreCase(message)){
				last = new Event(serial, message, function, target!=null ? target : object, System.currentTimeMillis());
				events.addLast(last);
				while(events.size()>MAX_EVENTS) events.removeFirst();
			}
			last.visits.add(new Visit(object, self, ret));
			version++;
		}
		Runnable l = listener;
		if(l!=null && !notifyPending){
			notifyPending = true;
			javax.swing.SwingUtilities.invokeLater(() -> { notifyPending = false; Runnable r = listener; if(r!=null) r.run(); });
		}
	}

	/** The events, newest first (copies: the script thread goes on adding) */
	static ArrayList<Event> recent(){
		ArrayList<Event> list = new ArrayList<Event>();
		synchronized(events){
			for(Event e : events){
				Event copy = new Event(e.serial, e.message, e.function, e.target, e.time);
				copy.visits.addAll(e.visits);
				list.add(0, copy);
			}
		}
		return list;
	}

	static int version(){ return version; }

	/** The stack closes: the messages that ran in it go, there is no script of theirs to open any more */
	static void stackClosed(OStack stack){
		synchronized(events){
			if(events.removeIf(e -> ranIn(e, stack))) version++;
		}
	}
	private static boolean ranIn(Event e, OStack stack){
		if(stack.owns(e.target)) return true;
		for(Visit v : e.visits) if(stack.owns(v.object) || v.self!=null && stack.owns(v.self)) return true;
		return false;
	}

	static void clear(){
		synchronized(events){ events.clear(); version++; }
	}
}
