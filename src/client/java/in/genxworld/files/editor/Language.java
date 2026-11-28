package in.genxworld.files.editor;

import java.util.Locale;

/** File types the editor knows. lineComment = what Ctrl+/ inserts. */
public enum Language {
	YAML("YAML", "#", 2),
	JSON("JSON", null, 2),
	PROPERTIES("Properties", "#", 4),
	TOML("TOML", "#", 4),
	XML("XML", null, 2),
	CODE("Code", "//", 4),
	SHELL("Shell", "#", 4),
	MARKDOWN("Markdown", null, 2),
	SQL("SQL", "--", 4),
	PLAIN("Plain text", null, 4);

	public final String label;
	public final String lineComment;
	public final int defaultIndent;

	Language(String label, String lineComment, int defaultIndent) {
		this.label = label;
		this.lineComment = lineComment;
		this.defaultIndent = defaultIndent;
	}

	public static Language of(String fileName) {
		String n = fileName.toLowerCase(Locale.ROOT);
		int dot = n.lastIndexOf('.');
		String ext = dot < 0 ? "" : n.substring(dot + 1);
		return switch (ext) {
			case "yml", "yaml" -> YAML;
			case "json", "mcmeta", "json5", "jsonc" -> JSON;
			case "properties", "conf", "cfg", "ini", "lang", "env" -> PROPERTIES;
			case "toml" -> TOML;
			case "xml", "html", "htm", "svg", "xhtml", "fxml", "pom" -> XML;
			case "java", "js", "mjs", "cjs", "ts", "kt", "kts", "groovy", "gradle", "c", "cpp", "h", "cs", "go", "rs", "lua", "php", "css", "scss" -> CODE;
			case "sh", "bash", "zsh", "bat", "cmd", "ps1", "py", "rb" -> SHELL;
			case "md", "markdown" -> MARKDOWN;
			case "sql" -> SQL;
			default -> n.equals("dockerfile") || n.equals("makefile") ? SHELL : PLAIN;
		};
	}

	/** Name for the status bar, e.g. "Java" rather than "Code". */
	public static String displayName(String fileName) {
		String n = fileName.toLowerCase(Locale.ROOT);
		String ext = n.lastIndexOf('.') < 0 ? "" : n.substring(n.lastIndexOf('.') + 1);
		return switch (ext) {
			case "java" -> "Java";
			case "js", "mjs", "cjs" -> "JavaScript";
			case "ts" -> "TypeScript";
			case "kt", "kts" -> "Kotlin";
			case "groovy", "gradle" -> "Groovy";
			case "c", "h" -> "C";
			case "cpp" -> "C++";
			case "cs" -> "C#";
			case "go" -> "Go";
			case "rs" -> "Rust";
			case "lua" -> "Lua";
			case "php" -> "PHP";
			case "css", "scss" -> "CSS";
			case "py" -> "Python";
			case "rb" -> "Ruby";
			case "bat", "cmd" -> "Batch";
			case "ps1" -> "PowerShell";
			case "html", "htm", "xhtml" -> "HTML";
			case "svg" -> "SVG";
			case "conf", "cfg", "ini" -> "Config";
			case "mcmeta" -> "JSON";
			case "txt" -> "Text";
			case "log" -> "Log";
			case "csv" -> "CSV";
			default -> of(fileName).label;
		};
	}

	public static boolean isText(String fileName) {
		String n = fileName.toLowerCase(Locale.ROOT);
		if (of(fileName) != PLAIN) return true;
		for (String e : new String[]{".txt", ".log", ".csv", ".tsv", ".sk", ".mcfunction", ".yml.disabled", ".cfg", ".list", ".dat_old.txt", ".gitignore", ".editorconfig"}) {
			if (n.endsWith(e)) return true;
		}
		return !n.contains(".");
	}

	public static boolean isImage(String fileName) {
		String n = fileName.toLowerCase(Locale.ROOT);
		return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg");
	}
}
