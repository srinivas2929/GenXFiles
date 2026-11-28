package in.genxworld.files.ui;

/** Server paths are "/"-separated and relative to the root ("" = root). */
public final class Paths {
	private Paths() {}

	public static String join(String dir, String name) {
		return dir.isEmpty() ? name : dir + "/" + name;
	}

	public static String parent(String path) {
		int i = path.lastIndexOf('/');
		return i < 0 ? "" : path.substring(0, i);
	}

	public static String name(String path) {
		int i = path.lastIndexOf('/');
		return i < 0 ? path : path.substring(i + 1);
	}
}
