import java.io.File;
import java.io.IOException;

/**
 * hz convert: a HyperCard stack made into an .hzb stack without a window (StackConverter). The HyperCard stack is only read.
 *
 *   hz convert <stack> [<out.hzb>] [--encoding japanese|roman|…] [--password <text>] [--json]
 *
 * Without out the stack goes beside the original as "<name>.hzb" ("<name> 2.hzb" when that is taken), as on the desktop.
 */
final class HzConvert {
	private HzConvert() {}

	static int main(String[] a) {
		String from = null, to = null, encoding = null, password = null;
		boolean json = false;
		for (int i = 0; i < a.length; i++) {
			String o = a[i];
			try {
				switch (o) {
					case "--encoding": encoding = a[++i]; break;
					case "--password": password = a[++i]; break;
					case "--json": json = true; break;
					default:
						if (o.startsWith("-")) return HzCli.usage("unknown option " + o);
						if (from == null) from = o; else if (to == null) to = o; else return HzCli.usage("hz convert <stack> [<out.hzb>]");
				}
			} catch (ArrayIndexOutOfBoundsException e) {
				return HzCli.usage(o + " needs a value");
			}
		}
		if (from == null) return HzCli.usage("hz convert <stack> [<out.hzb>] [--encoding japanese|roman|…] [--password <text>] [--json]");
		try {
			StackConverter.Result r = StackConverter.convert(new File(from), to == null ? null : new File(to), encoding, password, null);
			if (json) System.out.println(LspJson.write(LspJson.obj("path", r.out().getPath(), "name", r.name(), "encoding", r.encoding(),
				"cards", r.cards(), "backgrounds", r.backgrounds(), "resources", r.resources())));
			else System.out.println("Converted " + from + " to " + r.out().getPath() + " (" + r.cards() + " cards, " + r.backgrounds()
				+ " backgrounds, " + r.resources() + " resources; text " + r.encoding() + ")");
			return HzCli.OK;
		} catch (IOException e) {
			System.err.println("hz convert: " + e.getMessage());
			return HzCli.FAILED;
		}
	}
}
