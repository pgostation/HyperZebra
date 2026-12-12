import java.io.File;
import java.util.List;

/**
 * hz import (ENGINE-ASSETS-SPEC-ja.md §9): a package of assets (a .unitypackage, a Godot or Unity project, an asset pack ZIP or
 * folder) into a stack without a window, the report as TSV on stdout. With --list only what is in the package is printed.
 * Unlike hz run, this writes into the stack itself. Tile maps come in as tile layers; --baked draws them into card pictures.
 */
final class HzImport {
	private HzImport() {}

	static int main(String[] args) {
		String pkgPath = null, into = null, license = null, origin = "", card = null;
		boolean list = false, background = false, baked = false;
		for (int i = 0; i < args.length; i++) {
			String a = args[i];
			switch (a) {
				case "--into": if (++i < args.length) into = args[i]; break;
				case "--license": if (++i < args.length) license = args[i]; break;
				case "--origin": if (++i < args.length) origin = args[i]; break;
				case "--card": if (++i < args.length) card = args[i]; break;
				case "--background": background = true; break;
				case "--baked": baked = true; break;
				case "--list": list = true; break;
				default:
					if (a.startsWith("--")) { System.err.println("hz import: unknown option " + a); return HzCli.USAGE; }
					pkgPath = a;
			}
		}
		if (pkgPath == null || (!list && into == null)) {
			System.err.println("usage: hz import <package> --into <stack> [--card <number>] [--background] [--baked] [--license <name>] [--origin <text>] | hz import <package> --list");
			return HzCli.USAGE;
		}
		File pf = new File(pkgPath);
		if (!pf.exists()) { System.err.println("hz import: no such file: " + pkgPath); return HzCli.USAGE; }
		try (EnginePackage pkg = EnginePackage.open(pf)) {
			if (list) {
				System.out.println("path\ttype\tlicense\tclass\tnot taken in");
				for (EnginePackage.Entry e : pkg.entries)
					System.out.println(e.path + "\t" + e.type + "\t" + e.license.license + "\t" + e.license.klass + "\t" + e.notTaken);
				return HzCli.OK;
			}
			File sf = new File(into).getAbsoluteFile();
			if (!sf.exists()) { System.err.println("hz import: no such stack: " + into); return HzCli.NO_STACK; }
			OStack stack = new OStack(null);
			stack.rsrc = new Rsrc(stack);
			HZ.setStack(stack);
			if (!HeadlessStacks.open(stack, sf.getPath(), false)) { System.err.println("hz import: cannot open the stack " + into); return HzCli.NO_STACK; }
			if (card != null) {
				int n;
				try { n = Integer.parseInt(card.trim()); } catch (NumberFormatException e) { System.err.println("hz import: --card takes a card's number"); return HzCli.USAGE; }
				OCard cd;
				try { cd = n >= 1 && n <= stack.cardIdList.size() ? OCard.getOCard(stack, stack.cardIdList.get(n - 1), false) : null; } catch (xTalkException e) { cd = null; }
				if (cd == null) { System.err.println("hz import: no card " + n); return HzCli.USAGE; }
				stack.curCard = cd;
			}
			List<EngineAssetImport.Choice> choices = EngineAssetImport.all(pkg);
			for (EngineAssetImport.Choice c : choices) {
				if (license != null && !c.entry.license.known()) c.license = license;
				c.origin = origin;
			}
			EngineAssetImport.Report r = EngineAssetImport.run(pkg, choices, stack.curCard, background, baked);
			System.out.print(r.tsv());
			if (!r.taken.isEmpty() && !XMLwrite.withoutAutosave(stack).saveStackNow()) { System.err.println("hz import: the stack could not be saved"); return HzCli.FAILED; }
			return r.taken.isEmpty() ? HzCli.FAILED : HzCli.OK;
		} catch (java.io.IOException e) {
			System.err.println("hz import: " + e.getMessage());
			return HzCli.FAILED;
		}
	}
}
