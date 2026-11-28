package in.genxworld.files.editor;

import com.mojang.blaze3d.platform.InputConstants;
import in.genxworld.files.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A real code editor: monospace font, line numbers, syntax colours, selection, clipboard, undo/redo, smart indent,
 * bracket matching, find/replace. Lines are stored without line endings; the screen decides how they are saved.
 */
public final class CodeArea {
	public static final int LINE_H = 11;
	private static final int TAB_W = 4;
	private static final int BG = 0xFF1E1F22;
	private static final int GUTTER_BG = 0xFF1E1F22;
	private static final int GUTTER_TEXT = 0xFF4E5157;
	private static final int GUTTER_CURRENT = 0xFFA1A3AB;
	private static final int CURRENT_LINE = 0xFF26282E;
	private static final int SELECTION = 0xFF214283;
	private static final int FIND_MATCH = 0xFF3B4D2E;
	private static final int ERROR_LINE = 0xFF4A2426;
	private static final int CARET = 0xFFCED0D6;
	private static final int BRACKET = 0xFF5A6E8C;
	private static final int INDENT_GUIDE = 0xFF2C2E33;

	private final Minecraft mc = Minecraft.getInstance();
	private final List<String> lines = new ArrayList<>();
	private Language lang = Language.PLAIN;

	private int cl, cc, al, ac;          // caret line/col and selection anchor
	private int desiredVcol = -1;
	private int topLine;
	private float scrollX;
	public int x, y, w, h;

	private String indentUnit = "  ";
	private boolean focused = true;
	private long lastInput = System.currentTimeMillis();
	private int errorLine = -1;
	private String findQuery = "";
	private boolean findCase;

	private float charW = -1;

	// undo
	private record Edit(int id, int kind, int l, int c, String removed, String inserted,
						int bl, int bc, int bal, int bac, int el, int ec, long time) {}
	private static final int K_OTHER = 0, K_TYPE = 1, K_BACK = 2, K_DEL = 3;
	private final Deque<Edit> undo = new ArrayDeque<>();
	private final Deque<Edit> redo = new ArrayDeque<>();
	private int nextEditId = 1;
	private int savedEditId = 0;

	// highlighting
	private final List<Integer> states = new ArrayList<>();  // state at the start of line i, valid for i < states.size()
	private record Cached(String src, int state, int[] colors) {}
	private final Map<Integer, Cached> colorCache = new HashMap<>();

	// mouse
	private boolean dragging;
	private boolean draggingBar;
	private long lastClick;
	private int clickCount;
	private int lastClickLine = -1, lastClickCol = -1;

	private Runnable changeListener = () -> {};

	public CodeArea() {
		lines.add("");
	}

	// ───────────────────────────── content ─────────────────────────────

	public void setText(String text, Language language) {
		this.lang = language;
		lines.clear();
		for (String s : text.split("\n", -1)) lines.add(s);
		cl = cc = al = ac = 0;
		topLine = 0;
		scrollX = 0;
		undo.clear();
		redo.clear();
		savedEditId = 0;
		states.clear();
		colorCache.clear();
		errorLine = -1;
		indentUnit = detectIndent();
	}

	public String getText() {
		return String.join("\n", lines);
	}

	public int lineCount() { return lines.size(); }
	public int caretLine() { return cl; }
	public int caretCol() { return cc; }
	public Language language() { return lang; }
	public String indentLabel() { return indentUnit.equals("\t") ? "Tabs" : indentUnit.length() + " spaces"; }
	public boolean isModified() { return currentEditId() != savedEditId; }
	public void markSaved() { savedEditId = currentEditId(); }
	public void setFocused(boolean f) { focused = f; }
	public boolean isFocused() { return focused; }
	public void onChange(Runnable r) { changeListener = r; }
	public boolean hasSelection() { return cl != al || cc != ac; }

	public void setErrorLine(int oneBased) {
		errorLine = oneBased - 1;
		if (errorLine >= 0 && errorLine < lines.size()) goToLine(oneBased);
	}

	private int currentEditId() {
		return undo.isEmpty() ? 0 : undo.peek().id();
	}

	private String detectIndent() {
		int tabs = 0, two = 0, four = 0;
		for (int i = 0; i < Math.min(lines.size(), 500); i++) {
			String s = lines.get(i);
			if (s.startsWith("\t")) tabs++;
			int sp = 0;
			while (sp < s.length() && s.charAt(sp) == ' ') sp++;
			if (sp > 0 && sp < s.length()) {
				if (sp % 4 == 0) four++;
				else if (sp % 2 == 0) two++;
			}
		}
		if (tabs > two + four && lang != Language.YAML) return "\t";
		if (two > 0) return "  ";
		if (four > 0) return lang == Language.YAML || lang == Language.JSON ? (two == 0 && four > 0 ? "    " : "  ") : "    ";
		return " ".repeat(lang.defaultIndent);
	}

	// ───────────────────────────── geometry ─────────────────────────────

	private Font font() { return mc.font; }

	private float charW() {
		if (charW < 0) {
			int wd = font().width(Theme.mono("M".repeat(100), 0xFFFFFF));
			charW = wd <= 0 ? 6 : wd / 100f;
		}
		return charW;
	}

	private int gutterW() {
		int digits = Math.max(3, String.valueOf(lines.size()).length());
		return Math.round(digits * charW()) + 16;
	}

	private int textX() { return x + gutterW() + 4; }
	private int textW() { return w - gutterW() - 4 - 8; }
	public int visibleLines() { return Math.max(1, h / LINE_H); }

	private static int vcol(String s, int col) {
		int v = 0;
		for (int i = 0; i < col && i < s.length(); i++) v = s.charAt(i) == '\t' ? (v / TAB_W + 1) * TAB_W : v + 1;
		return v;
	}

	private static int colAtV(String s, int target) {
		int v = 0;
		for (int i = 0; i < s.length(); i++) {
			int nv = s.charAt(i) == '\t' ? (v / TAB_W + 1) * TAB_W : v + 1;
			if (target <= v) return i;
			if (target < nv) return target - v < nv - target ? i : i + 1;
			v = nv;
		}
		return s.length();
	}

	// ───────────────────────────── rendering ─────────────────────────────

	public void render(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		float cw = charW();
		int gw = gutterW();
		int tx = textX();
		int tw = textW();
		int vis = visibleLines() + 1;
		ensureStates(Math.min(lines.size(), topLine + vis + 1));

		g.fill(x, y, x + w, y + h, BG);
		g.fill(x, y, x + gw, y + h, GUTTER_BG);
		g.fill(x + gw, y, x + gw + 1, y + h, 0xFF2B2D30);

		int sL = Math.min(cl, al), eL = Math.max(cl, al);
		int sC = cl < al || (cl == al && cc < ac) ? cc : ac;
		int eC = cl < al || (cl == al && cc < ac) ? ac : cc;
		boolean sel = hasSelection();
		int[] bracket = matchingBracket();

		g.enableScissor(x + gw + 1, y, x + w, y + h);
		int firstV = (int) Math.floor(scrollX / cw);
		int colsVisible = (int) Math.ceil(tw / cw) + 4;
		for (int i = topLine; i < Math.min(lines.size(), topLine + vis); i++) {
			int ly = y + (i - topLine) * LINE_H;
			String s = lines.get(i);
			if (i == errorLine) g.fill(x + gw + 1, ly, x + w, ly + LINE_H, ERROR_LINE);
			else if (i == cl && !sel && focused) g.fill(x + gw + 1, ly, x + w, ly + LINE_H, CURRENT_LINE);

			// indent guides
			int lead = 0;
			while (lead < s.length() && (s.charAt(lead) == ' ' || s.charAt(lead) == '\t')) lead++;
			int leadV = vcol(s, lead);
			int unitV = indentUnit.equals("\t") ? TAB_W : indentUnit.length();
			for (int v = unitV; v < leadV && unitV > 0; v += unitV) {
				int gx = tx + Math.round(v * cw - scrollX);
				if (gx > tx) g.fill(gx, ly, gx + 1, ly + LINE_H, INDENT_GUIDE);
			}

			// find matches
			if (!findQuery.isEmpty() && s.length() >= findQuery.length()) {
				String hay = findCase ? s : s.toLowerCase(Locale.ROOT);
				String needle = findCase ? findQuery : findQuery.toLowerCase(Locale.ROOT);
				int from = 0, count = 0;
				while ((from = hay.indexOf(needle, from)) >= 0 && count++ < 200) {
					int x0 = tx + Math.round(vcol(s, from) * cw - scrollX);
					int x1 = tx + Math.round(vcol(s, from + needle.length()) * cw - scrollX);
					g.fill(x0, ly, x1, ly + LINE_H, FIND_MATCH);
					from += Math.max(1, needle.length());
				}
			}

			// selection
			if (sel && i >= sL && i <= eL) {
				int a = i == sL ? vcol(s, sC) : 0;
				int b = i == eL ? vcol(s, eC) : vcol(s, s.length()) + 1;
				int x0 = tx + Math.round(a * cw - scrollX);
				int x1 = tx + Math.round(b * cw - scrollX);
				if (x1 > x0) g.fill(x0, ly, x1, ly + LINE_H, SELECTION);
			}

			// bracket match
			if (bracket != null) {
				for (int k = 0; k < 4; k += 2) {
					if (bracket[k] == i) {
						int bx = tx + Math.round(vcol(s, bracket[k + 1]) * cw - scrollX);
						g.outline(bx, ly, Math.max(2, Math.round(cw)), LINE_H, BRACKET);
					}
				}
			}

			// text
			if (!s.isEmpty()) {
				int from = colAtVStart(s, firstV);
				int to = Math.min(s.length(), colAtVStart(s, firstV + colsVisible));
				if (from < to) {
					int[] colors = colorsFor(i);
					MutableComponent line = Component.empty();
					int runStart = from;
					StringBuilder run = new StringBuilder();
					int v = vcol(s, from);
					for (int k = from; k < to; k++) {
						char ch = s.charAt(k);
						if (k > runStart && colors[k] != colors[runStart]) {
							line.append(Theme.mono(run.toString(), colors[runStart]));
							run.setLength(0);
							runStart = k;
						}
						if (ch == '\t') {
							int nv = (v / TAB_W + 1) * TAB_W;
							run.append(" ".repeat(nv - v));
							v = nv;
						} else {
							run.append(ch);
							v++;
						}
					}
					if (!run.isEmpty()) line.append(Theme.mono(run.toString(), colors[runStart]));
					int startX = tx + Math.round(vcol(s, from) * cw - scrollX);
					g.text(font(), line, startX, ly + 2, 0xFFFFFFFF, false);
				}
			}
		}

		// caret
		if (focused && ((System.currentTimeMillis() - lastInput) % 1060 < 600) && cl >= topLine && cl < topLine + vis) {
			int cx = tx + Math.round(vcol(lines.get(cl), cc) * cw - scrollX);
			int cy = y + (cl - topLine) * LINE_H;
			g.fill(cx, cy, cx + 1, cy + LINE_H, CARET);
			mc.textInputManager().setTextInputArea(cx, cy, cx + 1, cy + LINE_H);
		}
		g.disableScissor();

		// gutter numbers
		for (int i = topLine; i < Math.min(lines.size(), topLine + vis); i++) {
			int ly = y + (i - topLine) * LINE_H;
			String num = String.valueOf(i + 1);
			int col = i == errorLine ? Theme.DANGER : i == cl ? GUTTER_CURRENT : GUTTER_TEXT;
			Component c = Theme.mono(num, col);
			g.text(font(), c, x + gw - 8 - font().width(c), ly + 2, 0xFFFFFFFF, false);
			if (i == errorLine) g.fill(x + 2, ly + 3, x + 5, ly + LINE_H - 3, Theme.DANGER);
		}

		// scrollbar
		int total = lines.size() + visibleLines() - 1;
		if (lines.size() > visibleLines()) {
			int trackX = x + w - 6;
			int thumbH = Math.max(16, h * visibleLines() / total);
			int thumbY = y + (int) ((h - thumbH) * (topLine / (double) Math.max(1, lines.size() - 1)));
			g.fill(trackX, y, trackX + 6, y + h, 0x20FFFFFF);
			boolean hover = mouseX >= trackX && mouseX < x + w && mouseY >= y && mouseY < y + h;
			g.fill(trackX + 1, thumbY, trackX + 5, thumbY + thumbH, draggingBar || hover ? 0xFF6B6E75 : 0xFF4A4D53);
			if (errorLine >= 0) {
				int ey = y + (int) (h * (errorLine / (double) Math.max(1, lines.size())));
				g.fill(trackX, ey, trackX + 6, ey + 2, Theme.DANGER);
			}
		}
	}

	/** First char index whose visual column is >= target. */
	private static int colAtVStart(String s, int target) {
		if (target <= 0) return 0;
		int v = 0;
		for (int i = 0; i < s.length(); i++) {
			if (v >= target) return i;
			v = s.charAt(i) == '\t' ? (v / TAB_W + 1) * TAB_W : v + 1;
		}
		return s.length();
	}

	private void ensureStates(int upTo) {
		if (states.isEmpty()) states.add(Highlighter.S_NORMAL);
		int[] out = new int[1];
		while (states.size() <= upTo && states.size() <= lines.size()) {
			int i = states.size() - 1;
			if (i >= lines.size()) break;
			colorsFor(i, out);
			states.add(out[0]);
		}
	}

	private int[] colorsFor(int i) {
		return colorsFor(i, null);
	}

	private int[] colorsFor(int i, int[] outState) {
		String s = lines.get(i);
		int st = i < states.size() ? states.get(i) : Highlighter.S_NORMAL;
		Cached c = colorCache.get(i);
		if (c != null && c.src == s && c.state == st && outState == null) return c.colors;
		int[] out = outState == null ? new int[1] : outState;
		int[] colors = Highlighter.colors(lang, s, st, out);
		if (colorCache.size() > 4000) colorCache.clear();
		colorCache.put(i, new Cached(s, st, colors));
		return colors;
	}

	private void invalidateFrom(int line) {
		while (states.size() > line + 1) states.remove(states.size() - 1);
		colorCache.keySet().removeIf(k -> k >= line);
	}

	// ───────────────────────────── editing core ─────────────────────────────

	private String textRange(int l1, int c1, int l2, int c2) {
		if (l1 == l2) return lines.get(l1).substring(c1, c2);
		StringBuilder b = new StringBuilder(lines.get(l1).substring(c1));
		for (int i = l1 + 1; i < l2; i++) b.append('\n').append(lines.get(i));
		b.append('\n').append(lines.get(l2), 0, c2);
		return b.toString();
	}

	/** Replaces [l1:c1, l2:c2) with text; returns the end position {line, col}. No undo bookkeeping. */
	private int[] rawReplace(int l1, int c1, int l2, int c2, String text) {
		String prefix = lines.get(l1).substring(0, c1);
		String suffix = lines.get(l2).substring(c2);
		for (int i = l2; i > l1; i--) lines.remove(i);
		String[] parts = text.split("\n", -1);
		int endCol;
		if (parts.length == 1) {
			lines.set(l1, prefix + parts[0] + suffix);
			endCol = c1 + parts[0].length();
		} else {
			lines.set(l1, prefix + parts[0]);
			List<String> add = new ArrayList<>(parts.length - 1);
			for (int i = 1; i < parts.length - 1; i++) add.add(parts[i]);
			add.add(parts[parts.length - 1] + suffix);
			lines.addAll(l1 + 1, add);
			endCol = parts[parts.length - 1].length();
		}
		invalidateFrom(l1);
		errorLine = -1;
		return new int[]{l1 + parts.length - 1, endCol};
	}

	private static int[] endOf(int l, int c, String text) {
		int nl = 0, last = -1;
		for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') { nl++; last = i; }
		return nl == 0 ? new int[]{l, c + text.length()} : new int[]{l + nl, text.length() - last - 1};
	}

	/** The one place text changes: records undo, moves the caret to the end of the new text. */
	private void replace(int l1, int c1, int l2, int c2, String text, int kind) {
		if (l1 > l2 || (l1 == l2 && c1 > c2)) { int t = l1; l1 = l2; l2 = t; t = c1; c1 = c2; c2 = t; }
		String removed = textRange(l1, c1, l2, c2);
		if (removed.isEmpty() && text.isEmpty()) return;
		int bl = cl, bc = cc, bal = al, bac = ac;
		int[] end = rawReplace(l1, c1, l2, c2, text);
		cl = al = end[0];
		cc = ac = end[1];
		long now = System.currentTimeMillis();
		Edit last = undo.peek();
		boolean merged = false;
		if (last != null && last.id() != savedEditId && now - last.time() < 1000) {
			if (kind == K_TYPE && last.kind() == K_TYPE && removed.isEmpty() && last.removed().isEmpty()
					&& last.el() == l1 && last.ec() == c1 && !text.contains("\n")
					&& !(text.equals(" ") && !last.inserted().endsWith(" "))) {
				undo.pop();
				undo.push(new Edit(last.id(), K_TYPE, last.l(), last.c(), "", last.inserted() + text, last.bl(), last.bc(), last.bal(), last.bac(), cl, cc, now));
				merged = true;
			} else if (kind == K_BACK && last.kind() == K_BACK && text.isEmpty() && last.inserted().isEmpty()
					&& l2 == last.l() && c2 == last.c() && !removed.contains("\n")) {
				undo.pop();
				undo.push(new Edit(last.id(), K_BACK, l1, c1, removed + last.removed(), "", last.bl(), last.bc(), last.bal(), last.bac(), cl, cc, now));
				merged = true;
			} else if (kind == K_DEL && last.kind() == K_DEL && text.isEmpty() && last.inserted().isEmpty()
					&& l1 == last.l() && c1 == last.c() && !removed.contains("\n")) {
				undo.pop();
				undo.push(new Edit(last.id(), K_DEL, l1, c1, last.removed() + removed, "", last.bl(), last.bc(), last.bal(), last.bac(), cl, cc, now));
				merged = true;
			}
		}
		if (!merged) {
			undo.push(new Edit(nextEditId++, kind, l1, c1, removed, text, bl, bc, bal, bac, cl, cc, now));
			while (undo.size() > 2000) undo.removeLast();
		}
		redo.clear();
		desiredVcol = -1;
		touch();
		changeListener.run();
	}

	public void undo() {
		Edit e = undo.poll();
		if (e == null) return;
		int[] end = endOf(e.l(), e.c(), e.inserted());
		rawReplace(e.l(), e.c(), end[0], end[1], e.removed());
		cl = e.bl(); cc = e.bc(); al = e.bal(); ac = e.bac();
		clampCaret();
		redo.push(e);
		touch();
		changeListener.run();
	}

	public void redo() {
		Edit e = redo.poll();
		if (e == null) return;
		int[] end = endOf(e.l(), e.c(), e.removed());
		rawReplace(e.l(), e.c(), end[0], end[1], e.inserted());
		cl = al = e.el(); cc = ac = e.ec();
		clampCaret();
		undo.push(e);
		touch();
		changeListener.run();
	}

	private void clampCaret() {
		cl = Math.max(0, Math.min(cl, lines.size() - 1));
		al = Math.max(0, Math.min(al, lines.size() - 1));
		cc = Math.max(0, Math.min(cc, lines.get(cl).length()));
		ac = Math.max(0, Math.min(ac, lines.get(al).length()));
	}

	private void touch() {
		lastInput = System.currentTimeMillis();
		reveal();
	}

	private int[] selStart() {
		return (cl < al || (cl == al && cc < ac)) ? new int[]{cl, cc} : new int[]{al, ac};
	}

	private int[] selEnd() {
		return (cl < al || (cl == al && cc < ac)) ? new int[]{al, ac} : new int[]{cl, cc};
	}

	public String selectedText() {
		if (!hasSelection()) return "";
		int[] a = selStart(), b = selEnd();
		return textRange(a[0], a[1], b[0], b[1]);
	}

	public void insert(String text) {
		insert(text, K_OTHER);
	}

	private void insert(String text, int kind) {
		int[] a = selStart(), b = selEnd();
		replace(a[0], a[1], b[0], b[1], text, kind);
	}

	// ───────────────────────────── caret movement ─────────────────────────────

	private void moveTo(int line, int col, boolean select) {
		cl = Math.max(0, Math.min(line, lines.size() - 1));
		cc = Math.max(0, Math.min(col, lines.get(cl).length()));
		if (!select) { al = cl; ac = cc; }
		touch();
	}

	public void selectAll() {
		al = 0; ac = 0;
		cl = lines.size() - 1;
		cc = lines.get(cl).length();
		touch();
	}

	public void goToLine(int oneBased) {
		int l = Math.max(0, Math.min(oneBased - 1, lines.size() - 1));
		moveTo(l, 0, false);
		topLine = Math.max(0, l - visibleLines() / 3);
	}

	public void reveal() {
		int vis = visibleLines();
		if (cl < topLine) topLine = cl;
		if (cl >= topLine + vis) topLine = cl - vis + 1;
		topLine = Math.max(0, Math.min(topLine, Math.max(0, lines.size() - 1)));
		if (w <= 0) return;
		float cx = vcol(lines.get(cl), cc) * charW();
		int tw = textW();
		if (cx < scrollX) scrollX = Math.max(0, cx - tw / 4f);
		else if (cx > scrollX + tw - 8) scrollX = cx - tw + tw / 4f;
	}

	private static int charClass(char ch) {
		if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '-') return 2;
		if (Character.isWhitespace(ch)) return 0;
		return 1;
	}

	private int[] wordLeft(int l, int c) {
		if (c == 0) return l == 0 ? new int[]{0, 0} : new int[]{l - 1, lines.get(l - 1).length()};
		String s = lines.get(l);
		int i = c;
		while (i > 0 && charClass(s.charAt(i - 1)) == 0) i--;
		if (i > 0) {
			int k = charClass(s.charAt(i - 1));
			while (i > 0 && charClass(s.charAt(i - 1)) == k) i--;
		}
		return new int[]{l, i};
	}

	private int[] wordRight(int l, int c) {
		String s = lines.get(l);
		if (c >= s.length()) return l >= lines.size() - 1 ? new int[]{l, c} : new int[]{l + 1, 0};
		int i = c;
		int k = charClass(s.charAt(i));
		while (i < s.length() && charClass(s.charAt(i)) == k) i++;
		while (i < s.length() && charClass(s.charAt(i)) == 0) i++;
		return new int[]{l, i};
	}

	private void vertical(int delta, boolean select) {
		String s = lines.get(cl);
		if (desiredVcol < 0) desiredVcol = vcol(s, cc);
		int target = Math.max(0, Math.min(lines.size() - 1, cl + delta));
		if (target == cl) {
			moveTo(cl, delta < 0 ? 0 : s.length(), select);
			return;
		}
		int keep = desiredVcol;
		moveTo(target, colAtV(lines.get(target), keep), select);
		desiredVcol = keep;
	}

	// ───────────────────────────── keys ─────────────────────────────

	private static boolean shortcut(KeyEvent e, char letter) {
		int kc = e.shortcutKey();
		if (kc >= 'a' && kc <= 'z') return kc == letter;
		if (kc >= 'A' && kc <= 'Z') return kc + 32 == letter;
		return e.key() == InputConstants.KEY_A + (letter - 'a');
	}

	/** Modifier state from the event, or from the live keyboard (some input sources send no modifiers). */
	public static boolean ctrl(KeyEvent e) {
		return e.hasControlDownWithQuirk() || Minecraft.getInstance().hasControlDown();
	}

	public static boolean shift(KeyEvent e) {
		return e.hasShiftDown() || Minecraft.getInstance().hasShiftDown();
	}

	/** Editing keys. Returns true when the key was used. */
	public boolean keyPressed(KeyEvent e) {
		int key = e.key();
		boolean ctrl = ctrl(e);
		boolean shift = shift(e);
		boolean alt = e.hasAltDown() || Minecraft.getInstance().hasAltDown();

		if (ctrl && !alt) {
			if (shortcut(e, 'a')) { selectAll(); return true; }
			if (shortcut(e, 'c')) { copy(); return true; }
			if (shortcut(e, 'x')) { cut(); return true; }
			if (shortcut(e, 'v')) { paste(); return true; }
			if (shortcut(e, 'z')) { if (shift) redo(); else undo(); return true; }
			if (shortcut(e, 'y')) { redo(); return true; }
			if (shortcut(e, 'd')) { duplicate(); return true; }
			if (shortcut(e, 'k') && shift) { deleteLines(); return true; }
			if (key == InputConstants.KEY_SLASH) { toggleComment(); return true; }
		}
		if (alt && !ctrl && (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN)) {
			moveLines(key == InputConstants.KEY_UP ? -1 : 1);
			return true;
		}

		switch (key) {
			case InputConstants.KEY_LEFT -> {
				if (hasSelection() && !shift) { int[] a = selStart(); moveTo(a[0], a[1], false); }
				else if (ctrl) { int[] p = wordLeft(cl, cc); moveTo(p[0], p[1], shift); }
				else if (cc > 0) moveTo(cl, cc - 1, shift);
				else if (cl > 0) moveTo(cl - 1, lines.get(cl - 1).length(), shift);
				desiredVcol = -1;
				return true;
			}
			case InputConstants.KEY_RIGHT -> {
				if (hasSelection() && !shift) { int[] b = selEnd(); moveTo(b[0], b[1], false); }
				else if (ctrl) { int[] p = wordRight(cl, cc); moveTo(p[0], p[1], shift); }
				else if (cc < lines.get(cl).length()) moveTo(cl, cc + 1, shift);
				else if (cl < lines.size() - 1) moveTo(cl + 1, 0, shift);
				desiredVcol = -1;
				return true;
			}
			case InputConstants.KEY_UP -> {
				if (ctrl) { topLine = Math.max(0, topLine - 1); return true; }
				vertical(-1, shift);
				return true;
			}
			case InputConstants.KEY_DOWN -> {
				if (ctrl) { topLine = Math.min(Math.max(0, lines.size() - 1), topLine + 1); return true; }
				vertical(1, shift);
				return true;
			}
			case InputConstants.KEY_PAGEUP -> { vertical(-visibleLines() + 1, shift); topLine = Math.max(0, topLine - visibleLines() + 1); return true; }
			case InputConstants.KEY_PAGEDOWN -> { vertical(visibleLines() - 1, shift); return true; }
			case InputConstants.KEY_HOME -> {
				if (ctrl) moveTo(0, 0, shift);
				else {
					String s = lines.get(cl);
					int first = 0;
					while (first < s.length() && Character.isWhitespace(s.charAt(first))) first++;
					moveTo(cl, cc == first ? 0 : first, shift);
				}
				desiredVcol = -1;
				return true;
			}
			case InputConstants.KEY_END -> {
				if (ctrl) moveTo(lines.size() - 1, lines.get(lines.size() - 1).length(), shift);
				else moveTo(cl, lines.get(cl).length(), shift);
				desiredVcol = -1;
				return true;
			}
			case InputConstants.KEY_BACKSPACE -> { backspace(ctrl); return true; }
			case InputConstants.KEY_DELETE -> { delete(ctrl); return true; }
			case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
				if (ctrl) { moveTo(cl, lines.get(cl).length(), false); }
				newline();
				return true;
			}
			case InputConstants.KEY_TAB -> {
				if (shift) outdent();
				else if (hasSelection() && cl != al) indentLines();
				else {
					if (indentUnit.equals("\t")) insert("\t", K_TYPE);
					else {
						int v = vcol(lines.get(cl), selStart()[1]);
						int n = indentUnit.length() - (v % indentUnit.length());
						insert(" ".repeat(n), K_TYPE);
					}
				}
				return true;
			}
			case InputConstants.KEY_ESCAPE -> {
				if (hasSelection()) { al = cl; ac = cc; return true; }
				return false;
			}
			default -> { return false; }
		}
	}

	public boolean charTyped(int codepoint) {
		if (codepoint < 32 || codepoint == 127) return false;
		String ch = new String(Character.toChars(codepoint));
		String s = lines.get(cl);
		char next = cc < s.length() ? s.charAt(cc) : '\0';
		char prev = cc > 0 ? s.charAt(cc - 1) : '\0';
		// type over an auto-inserted closer
		if (!hasSelection() && ch.length() == 1 && ")]}\"'`".indexOf(ch.charAt(0)) >= 0 && next == ch.charAt(0)) {
			moveTo(cl, cc + 1, false);
			return true;
		}
		// wrap a selection in quotes/brackets
		if (hasSelection() && ch.length() == 1 && "([{\"'`".indexOf(ch.charAt(0)) >= 0 && cl == al) {
			String inner = selectedText();
			String close = String.valueOf(closer(ch.charAt(0)));
			insert(ch + inner + close);
			int[] p = {cl, cc - 1};
			al = p[0]; ac = p[1] - inner.length(); cc = p[1];
			return true;
		}
		// auto-close pairs
		if (!hasSelection() && ch.length() == 1 && "([{\"".indexOf(ch.charAt(0)) >= 0
				&& (next == '\0' || Character.isWhitespace(next) || ",)]}:".indexOf(next) >= 0)
				&& !(ch.equals("\"") && (Character.isLetterOrDigit(prev) || countUnescaped(s.substring(0, cc), '"') % 2 == 1))) {
			insert(ch + closer(ch.charAt(0)), K_TYPE);
			moveTo(cl, cc - 1, false);
			return true;
		}
		if (!hasSelection() && ch.equals("'") && lang != Language.MARKDOWN && lang != Language.PLAIN
				&& !Character.isLetterOrDigit(prev) && (next == '\0' || Character.isWhitespace(next) || ",)]}".indexOf(next) >= 0)
				&& countUnescaped(s.substring(0, cc), '\'') % 2 == 0) {
			insert("''", K_TYPE);
			moveTo(cl, cc - 1, false);
			return true;
		}
		// closing bracket on an empty line: outdent once
		if (!hasSelection() && ch.length() == 1 && "}])".indexOf(ch.charAt(0)) >= 0 && s.substring(0, cc).isBlank() && cc > 0) {
			int remove = Math.min(cc, indentUnit.equals("\t") ? 1 : indentUnit.length());
			replace(cl, cc - remove, cl, cc, ch, K_TYPE);
			return true;
		}
		insert(ch, K_TYPE);
		return true;
	}

	private static int countUnescaped(String s, char q) {
		int n = 0;
		for (int i = 0; i < s.length(); i++) {
			if (s.charAt(i) == '\\') { i++; continue; }
			if (s.charAt(i) == q) n++;
		}
		return n;
	}

	private static char closer(char open) {
		return switch (open) {
			case '(' -> ')';
			case '[' -> ']';
			case '{' -> '}';
			default -> open;
		};
	}

	private void newline() {
		String s = lines.get(cl);
		int[] a = selStart();
		String before = lines.get(a[0]).substring(0, a[1]);
		int lead = 0;
		while (lead < before.length() && (before.charAt(lead) == ' ' || before.charAt(lead) == '\t')) lead++;
		String indent = before.substring(0, lead);
		String trimmed = before.stripTrailing();
		char last = trimmed.isEmpty() ? '\0' : trimmed.charAt(trimmed.length() - 1);
		int[] b = selEnd();
		String after = lines.get(b[0]).substring(b[1]);
		char nextCh = after.isBlank() ? '\0' : after.stripLeading().charAt(0);
		boolean opens = last == '{' || last == '[' || last == '(';
		if (opens && nextCh == closer(last)) {
			replace(a[0], a[1], b[0], b[1], "\n" + indent + indentUnit + "\n" + indent, K_OTHER);
			moveTo(cl - 1, lines.get(cl - 1).length(), false);
			return;
		}
		String extra = "";
		if (opens) extra = indentUnit;
		else if (lang == Language.YAML && last == ':' && !trimmed.stripLeading().startsWith("#")) extra = indentUnit;
		else if (lang == Language.YAML && (last == '|' || last == '>')) extra = indentUnit;
		else if (lang == Language.XML && last == '>' && !trimmed.endsWith("/>") && !trimmed.stripLeading().startsWith("</")
				&& trimmed.lastIndexOf('<') >= 0 && trimmed.indexOf("</", trimmed.lastIndexOf('<') - 1) < 0
				&& !trimmed.stripLeading().startsWith("<?") && !trimmed.stripLeading().startsWith("<!")) extra = indentUnit;
		else if (lang == Language.YAML && trimmed.stripLeading().startsWith("- ") && trimmed.stripLeading().length() > 2) {
			// keep list items aligned
		}
		if (s.isBlank() && a[0] == b[0]) {
			// pressing enter on a whitespace-only line keeps its indent
			indent = before;
		}
		replace(a[0], a[1], b[0], b[1], "\n" + indent + extra, K_OTHER);
	}

	private void backspace(boolean word) {
		if (hasSelection()) { insert("", K_OTHER); return; }
		if (cl == 0 && cc == 0) return;
		if (word) {
			int[] p = wordLeft(cl, cc);
			replace(p[0], p[1], cl, cc, "", K_OTHER);
			return;
		}
		String s = lines.get(cl);
		if (cc == 0) { replace(cl - 1, lines.get(cl - 1).length(), cl, 0, "", K_BACK); return; }
		// delete a whole indent unit inside leading spaces
		if (!indentUnit.equals("\t") && s.substring(0, cc).isBlank() && cc >= 2 && s.charAt(cc - 1) == ' ') {
			int v = vcol(s, cc);
			int n = v % indentUnit.length() == 0 ? indentUnit.length() : v % indentUnit.length();
			n = Math.min(n, cc);
			replace(cl, cc - n, cl, cc, "", K_BACK);
			return;
		}
		// remove an empty auto-closed pair
		if (cc < s.length() && "([{\"'`".indexOf(s.charAt(cc - 1)) >= 0 && s.charAt(cc) == closer(s.charAt(cc - 1))) {
			replace(cl, cc - 1, cl, cc + 1, "", K_BACK);
			return;
		}
		int step = Character.isLowSurrogate(s.charAt(cc - 1)) && cc >= 2 ? 2 : 1;
		replace(cl, cc - step, cl, cc, "", K_BACK);
	}

	private void delete(boolean word) {
		if (hasSelection()) { insert("", K_OTHER); return; }
		String s = lines.get(cl);
		if (cc >= s.length()) {
			if (cl < lines.size() - 1) replace(cl, cc, cl + 1, 0, "", K_DEL);
			return;
		}
		if (word) {
			int[] p = wordRight(cl, cc);
			replace(cl, cc, p[0], p[1], "", K_OTHER);
			return;
		}
		int step = Character.isHighSurrogate(s.charAt(cc)) && cc + 1 < s.length() ? 2 : 1;
		int l = cl, c = cc;
		replace(cl, cc, cl, cc + step, "", K_DEL);
		cl = al = l; cc = ac = c;
	}

	// ───────────────────────────── line operations ─────────────────────────────

	private int[] lineSpan() {
		int[] a = selStart(), b = selEnd();
		int last = b[0];
		if (b[1] == 0 && b[0] > a[0]) last--;
		return new int[]{a[0], last};
	}

	/** Replaces whole lines l1..l2 with new ones in one undo step, then restores a sensible selection. */
	private void replaceLines(int l1, int l2, List<String> repl, int caretLine, int caretCol, int anchorLine, int anchorCol) {
		replace(l1, 0, l2, lines.get(l2).length(), String.join("\n", repl), K_OTHER);
		cl = caretLine; cc = caretCol; al = anchorLine; ac = anchorCol;
		clampCaret();
		touch();
	}

	private void indentLines() {
		int[] span = lineSpan();
		List<String> out = new ArrayList<>();
		for (int i = span[0]; i <= span[1]; i++) out.add(lines.get(i).isEmpty() ? "" : indentUnit + lines.get(i));
		int d = indentUnit.length();
		replaceLines(span[0], span[1], out, cl, cc + (lines.get(cl).isEmpty() ? 0 : d), al, ac + (lines.get(al).isEmpty() ? 0 : d));
	}

	private void outdent() {
		int[] span = lineSpan();
		List<String> out = new ArrayList<>();
		int dc = 0, da = 0;
		for (int i = span[0]; i <= span[1]; i++) {
			String s = lines.get(i);
			int n = 0;
			if (s.startsWith("\t")) n = 1;
			else while (n < indentUnit.length() && n < s.length() && s.charAt(n) == ' ') n++;
			if (i == cl) dc = n;
			if (i == al) da = n;
			out.add(s.substring(n));
		}
		replaceLines(span[0], span[1], out, cl, Math.max(0, cc - dc), al, Math.max(0, ac - da));
	}

	public void toggleComment() {
		int[] span = lineSpan();
		if (lang == Language.XML) {
			String first = lines.get(span[0]).stripLeading(), last = lines.get(span[1]).stripTrailing();
			List<String> out = new ArrayList<>();
			for (int i = span[0]; i <= span[1]; i++) out.add(lines.get(i));
			if (first.startsWith("<!--") && last.endsWith("-->")) {
				out.set(0, out.get(0).replaceFirst("<!--\\s?", ""));
				String l = out.get(out.size() - 1);
				out.set(out.size() - 1, l.substring(0, l.lastIndexOf("-->")).replaceAll("\\s$", ""));
			} else {
				String l0 = out.get(0);
				int lead = l0.length() - l0.stripLeading().length();
				out.set(0, l0.substring(0, lead) + "<!-- " + l0.substring(lead));
				out.set(out.size() - 1, out.get(out.size() - 1) + " -->");
			}
			replaceLines(span[0], span[1], out, cl, cc, al, ac);
			return;
		}
		String p = lang.lineComment == null ? (lang == Language.JSON ? "//" : "#") : lang.lineComment;
		boolean all = true;
		int minIndent = Integer.MAX_VALUE;
		for (int i = span[0]; i <= span[1]; i++) {
			String s = lines.get(i);
			if (s.isBlank()) continue;
			String t = s.stripLeading();
			minIndent = Math.min(minIndent, s.length() - t.length());
			if (!t.startsWith(p)) all = false;
		}
		if (minIndent == Integer.MAX_VALUE) minIndent = 0;
		List<String> out = new ArrayList<>();
		int dc = 0, da = 0;
		for (int i = span[0]; i <= span[1]; i++) {
			String s = lines.get(i);
			String r;
			int delta;
			if (s.isBlank()) { r = s; delta = 0; }
			else if (all) {
				int at = s.indexOf(p);
				int len = p.length() + (at + p.length() < s.length() && s.charAt(at + p.length()) == ' ' ? 1 : 0);
				r = s.substring(0, at) + s.substring(at + len);
				delta = -len;
			} else {
				r = s.substring(0, minIndent) + p + " " + s.substring(minIndent);
				delta = p.length() + 1;
			}
			if (i == cl) dc = delta;
			if (i == al) da = delta;
			out.add(r);
		}
		replaceLines(span[0], span[1], out, cl, Math.max(0, cc + dc), al, Math.max(0, ac + da));
	}

	private void duplicate() {
		if (hasSelection()) {
			String t = selectedText();
			int[] b = selEnd();
			int l = b[0], c = b[1];
			replace(l, c, l, c, t, K_OTHER);
			int[] end = endOf(l, c, t);
			al = l; ac = c; cl = end[0]; cc = end[1];
			return;
		}
		int keep = cc;
		String s = lines.get(cl);
		replace(cl, s.length(), cl, s.length(), "\n" + s, K_OTHER);
		moveTo(cl, keep, false);
	}

	private void deleteLines() {
		int[] span = lineSpan();
		if (span[1] < lines.size() - 1) replace(span[0], 0, span[1] + 1, 0, "", K_OTHER);
		else if (span[0] > 0) replace(span[0] - 1, lines.get(span[0] - 1).length(), span[1], lines.get(span[1]).length(), "", K_OTHER);
		else replace(0, 0, span[1], lines.get(span[1]).length(), "", K_OTHER);
	}

	private void moveLines(int dir) {
		int[] span = lineSpan();
		if (dir < 0 && span[0] == 0) return;
		if (dir > 0 && span[1] >= lines.size() - 1) return;
		int from = dir < 0 ? span[0] - 1 : span[0];
		int to = dir < 0 ? span[1] : span[1] + 1;
		List<String> block = new ArrayList<>(lines.subList(span[0], span[1] + 1));
		List<String> out = new ArrayList<>();
		if (dir < 0) { out.addAll(block); out.add(lines.get(span[0] - 1)); }
		else { out.add(lines.get(span[1] + 1)); out.addAll(block); }
		replaceLines(from, to, out, cl + dir, cc, al + dir, ac);
	}

	// ───────────────────────────── clipboard ─────────────────────────────

	public void copy() {
		if (hasSelection()) mc.keyboardHandler.setClipboard(selectedText());
		else mc.keyboardHandler.setClipboard(lines.get(cl) + "\n");
	}

	public void cut() {
		if (hasSelection()) {
			mc.keyboardHandler.setClipboard(selectedText());
			insert("", K_OTHER);
		} else {
			mc.keyboardHandler.setClipboard(lines.get(cl) + "\n");
			deleteLines();
		}
	}

	public void paste() {
		String t = mc.keyboardHandler.getClipboard();
		if (t == null || t.isEmpty()) return;
		t = t.replace("\r\n", "\n").replace('\r', '\n');
		// whole-line paste (copied without a selection) goes above the current line
		if (!hasSelection() && t.endsWith("\n") && t.indexOf('\n') == t.length() - 1 && lines.get(cl).trim().length() > 0 && cc > 0) {
			int keep = cc;
			replace(cl, 0, cl, 0, t, K_OTHER);
			moveTo(cl, keep, false);
			return;
		}
		insert(t, K_OTHER);
	}

	// ───────────────────────────── find / replace ─────────────────────────────

	public void setFind(String query, boolean matchCase) {
		this.findQuery = query == null ? "" : query;
		this.findCase = matchCase;
	}

	public int countMatches() {
		if (findQuery.isEmpty()) return 0;
		Matcher m = pattern().matcher(getText());
		int n = 0;
		while (m.find()) n++;
		return n;
	}

	private Pattern pattern() {
		return Pattern.compile(Pattern.quote(findQuery), findCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	/** Selects the next (or previous) match. Returns false when there is none. */
	public boolean findNext(boolean forward) {
		if (findQuery.isEmpty()) return false;
		Pattern p = pattern();
		int[] from = forward ? selEnd() : selStart();
		int n = lines.size();
		for (int k = 0; k <= n; k++) {
			int li = forward ? (from[0] + k) % n : ((from[0] - k) % n + n) % n;
			String s = lines.get(li);
			Matcher m = p.matcher(s);
			int found = -1, len = 0;
			if (forward) {
				int start = k == 0 ? from[1] : 0;
				if (start <= s.length() && m.find(start)) { found = m.start(); len = m.end() - m.start(); }
			} else {
				int limit = k == 0 ? from[1] : s.length();
				while (m.find()) {
					if (m.end() <= limit) { found = m.start(); len = m.end() - m.start(); } else break;
				}
				if (k == 0 && found >= 0 && found + len > limit) found = -1;
			}
			if (found >= 0) {
				al = li; ac = found; cl = li; cc = found + len;
				touch();
				int vis = visibleLines();
				if (cl < topLine + 2 || cl > topLine + vis - 3) topLine = Math.max(0, cl - vis / 3);
				return true;
			}
		}
		return false;
	}

	public boolean replaceCurrent(String replacement) {
		if (findQuery.isEmpty()) return false;
		if (hasSelection() && pattern().matcher(selectedText()).matches()) insert(replacement, K_OTHER);
		return findNext(true);
	}

	public int replaceAll(String replacement) {
		if (findQuery.isEmpty()) return 0;
		String text = getText();
		Matcher m = pattern().matcher(text);
		int n = 0;
		StringBuilder sb = new StringBuilder();
		while (m.find()) { m.appendReplacement(sb, Matcher.quoteReplacement(replacement)); n++; }
		if (n == 0) return 0;
		m.appendTail(sb);
		int keepL = cl, keepC = cc;
		int lastL = lines.size() - 1;
		replace(0, 0, lastL, lines.get(lastL).length(), sb.toString(), K_OTHER);
		cl = al = Math.min(keepL, lines.size() - 1);
		cc = ac = Math.min(keepC, lines.get(cl).length());
		touch();
		return n;
	}

	// ───────────────────────────── brackets ─────────────────────────────

	/** {line, col, matchLine, matchCol} for the bracket at/before the caret, or null. */
	private int[] matchingBracket() {
		String s = lines.get(cl);
		int at = -1;
		if (cc < s.length() && "()[]{}".indexOf(s.charAt(cc)) >= 0) at = cc;
		else if (cc > 0 && "()[]{}".indexOf(s.charAt(cc - 1)) >= 0) at = cc - 1;
		if (at < 0) return null;
		char ch = s.charAt(at);
		int idx = "([{)]}".indexOf(ch);
		boolean open = idx < 3;
		char other = "([{)]}".charAt(open ? idx + 3 : idx - 3);
		int depth = 0;
		int l = cl, c = at;
		int budget = 200_000;
		while (budget-- > 0) {
			String line = lines.get(l);
			if (c >= 0 && c < line.length()) {
				char x = line.charAt(c);
				if (x == ch) depth++;
				else if (x == other && --depth == 0) return new int[]{cl, at, l, c};
			}
			if (open) {
				c++;
				if (c >= line.length()) { l++; c = 0; if (l >= lines.size()) return null; while (lines.get(l).isEmpty()) { l++; if (l >= lines.size()) return null; } }
			} else {
				c--;
				if (c < 0) { l--; if (l < 0) return null; c = lines.get(l).length() - 1; }
			}
		}
		return null;
	}

	// ───────────────────────────── mouse ─────────────────────────────

	private int[] posAt(double mx, double my) {
		int line = topLine + (int) Math.floor((my - y) / LINE_H);
		line = Math.max(0, Math.min(line, lines.size() - 1));
		double v = (mx - textX() + scrollX) / charW();
		int col = colAtV(lines.get(line), (int) Math.round(Math.max(0, v)));
		return new int[]{line, col};
	}

	public boolean isOver(double mx, double my) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	public boolean mouseClicked(double mx, double my, int button, boolean shift) {
		if (!isOver(mx, my)) { focused = false; return false; }
		focused = true;
		if (mx >= x + w - 7 && lines.size() > visibleLines()) {
			draggingBar = true;
			scrollBarTo(my);
			return true;
		}
		if (button != InputConstants.MOUSE_BUTTON_LEFT) return true;
		int[] p = posAt(mx, my);
		long now = System.currentTimeMillis();
		if (now - lastClick < 350 && p[0] == lastClickLine && Math.abs(p[1] - lastClickCol) <= 1) clickCount++;
		else clickCount = 1;
		lastClick = now;
		lastClickLine = p[0];
		lastClickCol = p[1];
		if (clickCount == 2) {
			String s = lines.get(p[0]);
			int a = p[1], b = p[1];
			int k = a < s.length() ? charClass(s.charAt(a)) : (a > 0 ? charClass(s.charAt(a - 1)) : 0);
			while (a > 0 && charClass(s.charAt(a - 1)) == k) a--;
			while (b < s.length() && charClass(s.charAt(b)) == k) b++;
			al = p[0]; ac = a; cl = p[0]; cc = b;
			touch();
		} else if (clickCount >= 3) {
			al = p[0]; ac = 0;
			if (p[0] < lines.size() - 1) { cl = p[0] + 1; cc = 0; } else { cl = p[0]; cc = lines.get(p[0]).length(); }
			touch();
		} else {
			moveTo(p[0], p[1], shift);
			dragging = true;
		}
		desiredVcol = -1;
		return true;
	}

	public boolean mouseDragged(double mx, double my) {
		if (draggingBar) { scrollBarTo(my); return true; }
		if (!dragging) return false;
		if (my < y) topLine = Math.max(0, topLine - 1);
		else if (my > y + h) topLine = Math.min(Math.max(0, lines.size() - 1), topLine + 1);
		int[] p = posAt(mx, Math.max(y, Math.min(y + h - 1, my)));
		cl = p[0];
		cc = p[1];
		lastInput = System.currentTimeMillis();
		float cx = vcol(lines.get(cl), cc) * charW();
		if (cx < scrollX) scrollX = Math.max(0, cx);
		else if (cx > scrollX + textW() - 8) scrollX = cx - textW() + 8;
		return true;
	}

	public void mouseReleased() {
		dragging = false;
		draggingBar = false;
	}

	private void scrollBarTo(double my) {
		double f = (my - y) / Math.max(1, h);
		topLine = (int) Math.max(0, Math.min(lines.size() - 1, Math.round(f * (lines.size() - 1))));
	}

	public boolean mouseScrolled(double mx, double my, double sx, double sy, boolean shift) {
		if (!isOver(mx, my)) return false;
		if (shift || sx != 0) {
			double amount = sx != 0 ? -sx : -sy;
			scrollX = (float) Math.max(0, scrollX + amount * charW() * 6);
		} else {
			topLine = (int) Math.max(0, Math.min(Math.max(0, lines.size() - 1), topLine - Math.round(sy * 3)));
		}
		return true;
	}
}
