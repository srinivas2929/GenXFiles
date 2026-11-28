package in.genxworld.files.editor;

import java.util.Set;

/**
 * Gives every character of a line a colour. Multi-line constructs (block comments, XML comments, TOML/Python
 * triple strings) are carried from line to line as a small state number.
 */
public final class Highlighter {
	public static final int TEXT = 0xFFDFE1E5;
	public static final int KEY = 0xFF56A8F5;
	public static final int STRING = 0xFF6AAB73;
	public static final int NUMBER = 0xFF2AACB8;
	public static final int KEYWORD = 0xFFCF8E6D;
	public static final int COMMENT = 0xFF7A7E85;
	public static final int PUNCT = 0xFFA9ABB0;
	public static final int TAG = 0xFFD5B778;
	public static final int ANNOTATION = 0xFFB3AE60;
	public static final int SPECIAL = 0xFFC77DBB;

	public static final int S_NORMAL = 0, S_BLOCK_COMMENT = 1, S_XML_COMMENT = 2, S_TRIPLE_DQ = 3, S_TRIPLE_SQ = 4;

	private static final Set<String> CODE_KW = Set.of(
			"abstract", "as", "async", "await", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
			"def", "default", "delete", "do", "double", "else", "enum", "export", "extends", "false", "final", "finally", "float",
			"for", "fun", "function", "if", "implements", "import", "in", "instanceof", "int", "interface", "is", "let", "long",
			"native", "new", "null", "object", "override", "package", "private", "protected", "public", "record", "return",
			"sealed", "short", "static", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "true", "try",
			"typeof", "val", "var", "void", "volatile", "when", "while", "yield", "undefined", "struct", "fn", "pub", "use",
			"mut", "impl", "local", "then", "end", "nil", "elif", "self", "None", "True", "False", "lambda", "from", "pass", "with");
	private static final Set<String> SHELL_KW = Set.of("if", "then", "else", "elif", "fi", "for", "do", "done", "while", "case", "esac",
			"function", "in", "return", "exit", "export", "local", "echo", "set", "cd", "def", "class", "import", "from", "and", "or",
			"not", "True", "False", "None", "rem", "goto", "call", "pass", "with", "as", "try", "except", "raise", "lambda", "print");
	private static final Set<String> SQL_KW = Set.of("select", "from", "where", "insert", "into", "values", "update", "set", "delete",
			"create", "table", "drop", "alter", "add", "primary", "key", "foreign", "references", "not", "null", "and", "or", "join",
			"left", "right", "inner", "outer", "on", "group", "by", "order", "limit", "as", "index", "if", "exists", "default",
			"varchar", "int", "integer", "text", "bigint", "boolean", "unique", "auto_increment", "desc", "asc", "having", "union");

	private Highlighter() {}

	/** Colours for line s; returns the state at the end of the line in out[0]. */
	public static int[] colors(Language lang, String s, int state, int[] out) {
		int[] c = new int[s.length()];
		java.util.Arrays.fill(c, TEXT);
		int end = switch (lang) {
			case YAML -> yaml(s, c);
			case JSON -> json(s, c);
			case PROPERTIES -> props(s, c);
			case TOML -> toml(s, c, state);
			case XML -> xml(s, c, state);
			case CODE -> code(s, c, state, CODE_KW, true);
			case SHELL -> shell(s, c, state);
			case SQL -> sql(s, c, state);
			case MARKDOWN -> markdown(s, c);
			default -> S_NORMAL;
		};
		if (out != null) out[0] = end;
		return c;
	}

	// ───────────────────────────── YAML ─────────────────────────────

	private static int yaml(String s, int[] c) {
		int n = s.length(), i = 0;
		while (i < n && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) i++;
		if (i >= n) return S_NORMAL;
		if (s.charAt(i) == '#') { fill(c, i, n, COMMENT); return S_NORMAL; }
		if (s.startsWith("---", i) || s.startsWith("...", i)) { fill(c, i, Math.min(n, i + 3), KEYWORD); return S_NORMAL; }
		while (i < n && s.charAt(i) == '-' && (i + 1 >= n || s.charAt(i + 1) == ' ')) {
			c[i] = PUNCT;
			i++;
			while (i < n && s.charAt(i) == ' ') i++;
		}
		if (i >= n) return S_NORMAL;
		// key?
		int keyEnd = yamlKeyEnd(s, i);
		if (keyEnd > 0) {
			fill(c, i, keyEnd, KEY);
			c[keyEnd] = PUNCT;
			i = keyEnd + 1;
		}
		yamlValue(s, c, i);
		return S_NORMAL;
	}

	/** Index of the ':' that ends a key starting at i, or -1. */
	private static int yamlKeyEnd(String s, int i) {
		int n = s.length();
		char q = s.charAt(i);
		if (q == '"' || q == '\'') {
			int j = closeQuote(s, i);
			if (j < n - 1 && s.charAt(j + 1) == ':' && (j + 2 >= n || s.charAt(j + 2) == ' ' || s.charAt(j + 2) == '\t')) return j + 1;
			return -1;
		}
		if (q == '{' || q == '[' || q == '&' || q == '*' || q == '!' || q == '|' || q == '>') return -1;
		for (int j = i; j < n; j++) {
			char ch = s.charAt(j);
			if (ch == '#' && j > i && s.charAt(j - 1) == ' ') return -1;
			if (ch == ':' && (j + 1 >= n || s.charAt(j + 1) == ' ' || s.charAt(j + 1) == '\t')) return j;
		}
		return -1;
	}

	private static void yamlValue(String s, int[] c, int i) {
		int n = s.length();
		while (i < n && s.charAt(i) == ' ') i++;
		if (i >= n) return;
		char ch = s.charAt(i);
		if (ch == '#') { fill(c, i, n, COMMENT); return; }
		if (ch == '&' || ch == '*' || ch == '!') {
			int j = i;
			while (j < n && s.charAt(j) != ' ') j++;
			fill(c, i, j, ANNOTATION);
			yamlValue(s, c, j);
			return;
		}
		if (ch == '|' || ch == '>') {
			int j = i + 1;
			while (j < n && "+-0123456789".indexOf(s.charAt(j)) >= 0) j++;
			fill(c, i, j, KEYWORD);
			trailingComment(s, c, j);
			return;
		}
		if (ch == '"' || ch == '\'') {
			int j = closeQuote(s, i);
			fill(c, i, j + 1, STRING);
			markup(s, c, i + 1, j);
			trailingComment(s, c, j + 1);
			return;
		}
		if (ch == '{' || ch == '[') {
			flow(s, c, i);
			return;
		}
		int end = n;
		for (int j = i; j < n; j++) if (s.charAt(j) == '#' && j > i && s.charAt(j - 1) == ' ') { end = j; break; }
		String word = s.substring(i, end).trim();
		int color = scalarColor(word);
		fill(c, i, end, color);
		if (color == TEXT) markup(s, c, i, end);
		if (end < n) fill(c, end, n, COMMENT);
	}

	/** Flow collections like {a: 1, b: [x, "y"]}. */
	private static void flow(String s, int[] c, int i) {
		int n = s.length();
		while (i < n) {
			char ch = s.charAt(i);
			if (ch == '#' && i > 0 && s.charAt(i - 1) == ' ') { fill(c, i, n, COMMENT); return; }
			if ("{}[],:".indexOf(ch) >= 0) { c[i] = PUNCT; i++; continue; }
			if (ch == '"' || ch == '\'') { int j = closeQuote(s, i); fill(c, i, j + 1, STRING); i = j + 1; continue; }
			if (ch == ' ') { i++; continue; }
			int j = i;
			while (j < n && ",:]}".indexOf(s.charAt(j)) < 0) j++;
			boolean key = j < n && s.charAt(j) == ':';
			fill(c, i, j, key ? KEY : scalarColor(s.substring(i, j).trim()));
			i = j;
		}
	}

	private static int scalarColor(String w) {
		String l = w.toLowerCase(java.util.Locale.ROOT);
		if (l.equals("true") || l.equals("false") || l.equals("yes") || l.equals("no") || l.equals("on") || l.equals("off")
				|| l.equals("null") || l.equals("~")) return KEYWORD;
		if (isNumber(w)) return NUMBER;
		return TEXT;
	}

	private static void trailingComment(String s, int[] c, int from) {
		for (int j = from; j < s.length(); j++) if (s.charAt(j) == '#' && (j == from || s.charAt(j - 1) == ' ')) { fill(c, j, s.length(), COMMENT); return; }
	}

	/** Minecraft text in values: <red>, </bold>, <#ff0000> MiniMessage tags, &a / §a colour codes, %placeholders%, {vars}. */
	private static void markup(String s, int[] c, int from, int to) {
		for (int j = from; j < to; j++) {
			char ch = s.charAt(j);
			if (ch == '<') {
				int k = s.indexOf('>', j);
				if (k > j && k < to && k - j < 60 && s.charAt(j + 1) != ' ') { fill(c, j, k + 1, TAG); j = k; }
			} else if ((ch == '&' || ch == '§') && j + 1 < to && "0123456789abcdefklmnorxABCDEFKLMNORX#".indexOf(s.charAt(j + 1)) >= 0) {
				fill(c, j, j + 2, SPECIAL);
				j++;
			} else if (ch == '%') {
				int k = s.indexOf('%', j + 1);
				if (k > j + 1 && k < to && k - j < 50 && s.substring(j + 1, k).indexOf(' ') < 0) { fill(c, j, k + 1, ANNOTATION); j = k; }
			} else if (ch == '{') {
				int k = s.indexOf('}', j + 1);
				if (k > j + 1 && k < to && k - j < 40 && s.substring(j + 1, k).indexOf(' ') < 0) { fill(c, j, k + 1, ANNOTATION); j = k; }
			}
		}
	}

	// ───────────────────────────── JSON ─────────────────────────────

	private static int json(String s, int[] c) {
		int n = s.length(), i = 0;
		while (i < n) {
			char ch = s.charAt(i);
			if (ch == '"') {
				int j = closeQuote(s, i);
				int k = j + 1;
				while (k < n && s.charAt(k) == ' ') k++;
				boolean key = k < n && s.charAt(k) == ':';
				fill(c, i, j + 1, key ? KEY : STRING);
				if (!key) markup(s, c, i + 1, j);
				i = j + 1;
			} else if (ch == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
				fill(c, i, n, COMMENT);
				break;
			} else if ("{}[],:".indexOf(ch) >= 0) {
				c[i++] = PUNCT;
			} else if (ch == '-' || Character.isDigit(ch)) {
				int j = i + 1;
				while (j < n && "0123456789.eE+-".indexOf(s.charAt(j)) >= 0) j++;
				fill(c, i, j, NUMBER);
				i = j;
			} else if (Character.isLetter(ch)) {
				int j = i;
				while (j < n && Character.isLetter(s.charAt(j))) j++;
				String w = s.substring(i, j);
				if (w.equals("true") || w.equals("false") || w.equals("null")) fill(c, i, j, KEYWORD);
				i = j;
			} else i++;
		}
		return S_NORMAL;
	}

	// ───────────────────────────── properties / ini / conf ─────────────────────────────

	private static int props(String s, int[] c) {
		int n = s.length(), i = 0;
		while (i < n && Character.isWhitespace(s.charAt(i))) i++;
		if (i >= n) return S_NORMAL;
		char ch = s.charAt(i);
		if (ch == '#' || ch == ';' || ch == '!' || s.startsWith("//", i)) { fill(c, i, n, COMMENT); return S_NORMAL; }
		if (ch == '[') { fill(c, i, n, TAG); return S_NORMAL; }
		int sep = -1;
		for (int j = i; j < n; j++) {
			char x = s.charAt(j);
			if (x == '\\') { j++; continue; }
			if (x == '=' || x == ':' || (x == ' ' && j + 1 < n && s.charAt(j + 1) == '{')) { sep = j; break; }
		}
		if (sep < 0) { fill(c, i, n, KEY); return S_NORMAL; }
		fill(c, i, sep, KEY);
		c[sep] = PUNCT;
		int v = sep + 1;
		while (v < n && s.charAt(v) == ' ') v++;
		if (v < n) {
			String w = s.substring(v).trim();
			if (w.startsWith("\"") || w.startsWith("'")) fill(c, v, n, STRING);
			else {
				int col = scalarColor(w);
				fill(c, v, n, col == TEXT ? STRING : col);
				markup(s, c, v, n);
			}
		}
		return S_NORMAL;
	}

	// ───────────────────────────── TOML ─────────────────────────────

	private static int toml(String s, int[] c, int state) {
		int n = s.length(), i = 0;
		if (state == S_TRIPLE_DQ || state == S_TRIPLE_SQ) {
			String q = state == S_TRIPLE_DQ ? "\"\"\"" : "'''";
			int e = s.indexOf(q);
			if (e < 0) { fill(c, 0, n, STRING); return state; }
			fill(c, 0, e + 3, STRING);
			i = e + 3;
			return tomlValue(s, c, i);
		}
		while (i < n && Character.isWhitespace(s.charAt(i))) i++;
		if (i >= n) return S_NORMAL;
		if (s.charAt(i) == '#') { fill(c, i, n, COMMENT); return S_NORMAL; }
		if (s.charAt(i) == '[') {
			int e = s.indexOf(']', i);
			e = e < 0 ? n : (e + 1 < n && s.charAt(e + 1) == ']' ? e + 2 : e + 1);
			fill(c, i, e, TAG);
			trailingComment(s, c, e);
			return S_NORMAL;
		}
		int eq = s.indexOf('=', i);
		if (eq < 0) return tomlValue(s, c, i);
		fill(c, i, eq, KEY);
		c[eq] = PUNCT;
		return tomlValue(s, c, eq + 1);
	}

	private static int tomlValue(String s, int[] c, int i) {
		int n = s.length();
		while (i < n) {
			char ch = s.charAt(i);
			if (ch == '#') { fill(c, i, n, COMMENT); return S_NORMAL; }
			if (s.startsWith("\"\"\"", i) || s.startsWith("'''", i)) {
				String q = s.substring(i, i + 3);
				int e = s.indexOf(q, i + 3);
				if (e < 0) { fill(c, i, n, STRING); return q.charAt(0) == '"' ? S_TRIPLE_DQ : S_TRIPLE_SQ; }
				fill(c, i, e + 3, STRING);
				i = e + 3;
			} else if (ch == '"' || ch == '\'') {
				int e = closeQuote(s, i);
				fill(c, i, e + 1, STRING);
				i = e + 1;
			} else if ("[]{},=".indexOf(ch) >= 0) {
				c[i++] = PUNCT;
			} else if (ch == ' ' || ch == '\t') {
				i++;
			} else {
				int j = i;
				while (j < n && " ,]}#".indexOf(s.charAt(j)) < 0) j++;
				String w = s.substring(i, j);
				fill(c, i, j, w.equals("true") || w.equals("false") ? KEYWORD : isNumber(w) || w.matches("\\d{4}-\\d\\d-\\d\\d.*") ? NUMBER : KEY);
				i = j;
			}
		}
		return S_NORMAL;
	}

	// ───────────────────────────── XML / HTML ─────────────────────────────

	private static int xml(String s, int[] c, int state) {
		int n = s.length(), i = 0;
		if (state == S_XML_COMMENT) {
			int e = s.indexOf("-->");
			if (e < 0) { fill(c, 0, n, COMMENT); return S_XML_COMMENT; }
			fill(c, 0, e + 3, COMMENT);
			i = e + 3;
		}
		while (i < n) {
			if (s.startsWith("<!--", i)) {
				int e = s.indexOf("-->", i + 4);
				if (e < 0) { fill(c, i, n, COMMENT); return S_XML_COMMENT; }
				fill(c, i, e + 3, COMMENT);
				i = e + 3;
			} else if (s.charAt(i) == '<') {
				int j = i + 1;
				if (j < n && (s.charAt(j) == '/' || s.charAt(j) == '?' || s.charAt(j) == '!')) j++;
				c[i] = PUNCT;
				if (j > i + 1) c[i + 1] = PUNCT;
				int k = j;
				while (k < n && !Character.isWhitespace(s.charAt(k)) && s.charAt(k) != '>' && s.charAt(k) != '/') k++;
				fill(c, j, k, TAG);
				i = k;
				while (i < n && s.charAt(i) != '>') {
					char ch = s.charAt(i);
					if (ch == '"' || ch == '\'') { int e = closeQuote(s, i); fill(c, i, e + 1, STRING); i = e + 1; }
					else if (ch == '=' || ch == '/' || ch == '?') { c[i++] = PUNCT; }
					else if (Character.isWhitespace(ch)) i++;
					else { int e = i; while (e < n && "= />\t".indexOf(s.charAt(e)) < 0) e++; fill(c, i, e, KEY); i = e; }
				}
				if (i < n) c[i++] = PUNCT;
			} else if (s.charAt(i) == '&') {
				int e = s.indexOf(';', i);
				if (e > i && e - i < 10) { fill(c, i, e + 1, SPECIAL); i = e + 1; } else i++;
			} else i++;
		}
		return S_NORMAL;
	}

	// ───────────────────────────── code (java, js, kotlin, …) ─────────────────────────────

	private static int code(String s, int[] c, int state, Set<String> kw, boolean slashComments) {
		int n = s.length(), i = 0;
		if (state == S_BLOCK_COMMENT) {
			int e = s.indexOf("*/");
			if (e < 0) { fill(c, 0, n, COMMENT); return S_BLOCK_COMMENT; }
			fill(c, 0, e + 2, COMMENT);
			i = e + 2;
		}
		while (i < n) {
			char ch = s.charAt(i);
			if (slashComments && s.startsWith("//", i)) { fill(c, i, n, COMMENT); return S_NORMAL; }
			if (slashComments && s.startsWith("/*", i)) {
				int e = s.indexOf("*/", i + 2);
				if (e < 0) { fill(c, i, n, COMMENT); return S_BLOCK_COMMENT; }
				fill(c, i, e + 2, COMMENT);
				i = e + 2;
			} else if (ch == '"' || ch == '\'' || ch == '`') {
				int e = closeQuote(s, i);
				fill(c, i, e + 1, STRING);
				i = e + 1;
			} else if (ch == '@' && i + 1 < n && Character.isJavaIdentifierStart(s.charAt(i + 1))) {
				int e = i + 1;
				while (e < n && (Character.isJavaIdentifierPart(s.charAt(e)) || s.charAt(e) == '.')) e++;
				fill(c, i, e, ANNOTATION);
				i = e;
			} else if (Character.isDigit(ch)) {
				int e = i;
				while (e < n && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '.' || s.charAt(e) == '_')) e++;
				fill(c, i, e, NUMBER);
				i = e;
			} else if (Character.isJavaIdentifierStart(ch)) {
				int e = i;
				while (e < n && Character.isJavaIdentifierPart(s.charAt(e))) e++;
				String w = s.substring(i, e);
				if (kw.contains(w)) fill(c, i, e, KEYWORD);
				else if (e < n && s.charAt(e) == '(') fill(c, i, e, KEY);
				else if (Character.isUpperCase(ch)) fill(c, i, e, TAG);
				i = e;
			} else {
				if ("{}[]();,.<>=+-*/%!&|^?:~".indexOf(ch) >= 0) c[i] = PUNCT;
				i++;
			}
		}
		return S_NORMAL;
	}

	private static int shell(String s, int[] c, int state) {
		int n = s.length(), i = 0;
		if (state == S_TRIPLE_DQ || state == S_TRIPLE_SQ) {
			String q = state == S_TRIPLE_DQ ? "\"\"\"" : "'''";
			int e = s.indexOf(q);
			if (e < 0) { fill(c, 0, n, STRING); return state; }
			fill(c, 0, e + 3, STRING);
			i = e + 3;
		}
		String t = s.trim().toLowerCase(java.util.Locale.ROOT);
		if (t.startsWith("rem ") || t.startsWith("::")) { fill(c, 0, n, COMMENT); return S_NORMAL; }
		while (i < n) {
			char ch = s.charAt(i);
			if (ch == '#') { fill(c, i, n, COMMENT); return S_NORMAL; }
			if (s.startsWith("\"\"\"", i) || s.startsWith("'''", i)) {
				String q = s.substring(i, i + 3);
				int e = s.indexOf(q, i + 3);
				if (e < 0) { fill(c, i, n, STRING); return q.charAt(0) == '"' ? S_TRIPLE_DQ : S_TRIPLE_SQ; }
				fill(c, i, e + 3, STRING);
				i = e + 3;
			} else if (ch == '"' || ch == '\'') {
				int e = closeQuote(s, i);
				fill(c, i, e + 1, STRING);
				i = e + 1;
			} else if (ch == '$' || ch == '%') {
				int e = i + 1;
				if (e < n && s.charAt(e) == '{') { int k = s.indexOf('}', e); e = k < 0 ? n : k + 1; }
				else while (e < n && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '_')) e++;
				fill(c, i, e, ANNOTATION);
				i = Math.max(e, i + 1);
			} else if (Character.isLetter(ch) || ch == '_') {
				int e = i;
				while (e < n && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '_')) e++;
				if (SHELL_KW.contains(s.substring(i, e))) fill(c, i, e, KEYWORD);
				i = e;
			} else if (Character.isDigit(ch)) {
				int e = i;
				while (e < n && (Character.isDigit(s.charAt(e)) || s.charAt(e) == '.')) e++;
				fill(c, i, e, NUMBER);
				i = e;
			} else {
				if ("|&;<>(){}[]=".indexOf(ch) >= 0) c[i] = PUNCT;
				i++;
			}
		}
		return S_NORMAL;
	}

	private static int sql(String s, int[] c, int state) {
		int n = s.length();
		int end = code(s.replace("--", "//"), c, state, Set.of(), true);
		for (int i = 0; i < n; ) {
			if (c[i] == COMMENT || c[i] == STRING) { i++; continue; }
			if (Character.isLetter(s.charAt(i))) {
				int e = i;
				while (e < n && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '_')) e++;
				if (SQL_KW.contains(s.substring(i, e).toLowerCase(java.util.Locale.ROOT))) fill(c, i, e, KEYWORD);
				else if (c[i] != KEY) fill(c, i, e, TEXT);
				i = e;
			} else i++;
		}
		return end;
	}

	private static int markdown(String s, int[] c) {
		int n = s.length();
		String t = s.stripLeading();
		int lead = n - t.length();
		if (t.startsWith("#")) { fill(c, lead, n, KEYWORD); return S_NORMAL; }
		if (t.startsWith(">")) { fill(c, lead, n, COMMENT); return S_NORMAL; }
		if (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ")) c[lead] = PUNCT;
		if (t.startsWith("```")) { fill(c, lead, n, STRING); return S_NORMAL; }
		for (int i = 0; i < n; i++) {
			char ch = s.charAt(i);
			if (ch == '`') { int e = s.indexOf('`', i + 1); if (e > i) { fill(c, i, e + 1, STRING); i = e; } }
			else if (ch == '[') { int e = s.indexOf(']', i); if (e > i) { fill(c, i, e + 1, KEY); i = e; } }
			else if (ch == '*' || ch == '_') c[i] = SPECIAL;
		}
		return S_NORMAL;
	}

	// ───────────────────────────── helpers ─────────────────────────────

	private static void fill(int[] c, int from, int to, int color) {
		for (int i = Math.max(0, from); i < Math.min(c.length, to); i++) c[i] = color;
	}

	/** Index of the closing quote for the quote at i (or the last index if it never closes). */
	static int closeQuote(String s, int i) {
		char q = s.charAt(i);
		for (int j = i + 1; j < s.length(); j++) {
			char ch = s.charAt(j);
			if (ch == '\\' && q != '\'') { j++; continue; }
			if (ch == q) {
				if (q == '\'' && j + 1 < s.length() && s.charAt(j + 1) == '\'') { j++; continue; } // YAML ''
				return j;
			}
		}
		return s.length() - 1;
	}

	static boolean isNumber(String w) {
		if (w.isEmpty()) return false;
		int i = (w.charAt(0) == '-' || w.charAt(0) == '+') ? 1 : 0;
		if (i >= w.length()) return false;
		boolean digit = false;
		for (; i < w.length(); i++) {
			char ch = w.charAt(i);
			if (Character.isDigit(ch)) digit = true;
			else if (ch != '.' && ch != '_' && ch != 'e' && ch != 'E') return false;
		}
		return digit;
	}
}
