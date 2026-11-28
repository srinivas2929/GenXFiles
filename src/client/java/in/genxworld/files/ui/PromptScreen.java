package in.genxworld.files.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

import java.util.function.Consumer;
import java.util.function.Function;

/** Asks for one line of text (file name, line number…). */
public class PromptScreen extends BaseScreen {
	private final String label;
	private final String initial;
	private final String okLabel;
	private final Consumer<String> onOk;
	private final Function<String, String> validator;
	private EditBox box;
	private String value;
	private String error = "";

	public PromptScreen(Screen parent, String title, String label, String initial, String okLabel,
						Function<String, String> validator, Consumer<String> onOk) {
		super(parent, title);
		this.label = label;
		this.initial = initial;
		this.okLabel = okLabel;
		this.validator = validator;
		this.onOk = onOk;
	}

	private int cw() { return Math.min(340, width - 40); }

	@Override
	protected void init() {
		super.init();
		int cw = cw(), ch = 118;
		int cx = (width - cw) / 2, cy = (height - ch) / 2;
		box = input(cx + 12, cy + 50, cw - 24, label, value == null ? initial : value);
		box.setResponder(v -> { value = v; error = ""; });
		// select the name part (before the extension) like a file manager does
		String v = box.getValue();
		int dot = v.lastIndexOf('.');
		box.moveCursorTo(0, false);
		box.moveCursorTo(dot > 0 ? dot : v.length(), true);
		setInitialFocus(box);
		addRenderableWidget(new FlatButton(cx + cw - 12 - 90, cy + ch - 28, 90, 20, okLabel, FlatButton.Kind.PRIMARY, this::submit));
		addRenderableWidget(new FlatButton(cx + cw - 12 - 90 - 6 - 80, cy + ch - 28, 80, 20, "Cancel", FlatButton.Kind.NORMAL, this::onClose));
	}

	private void submit() {
		String v = box.getValue().trim();
		String problem = validator == null ? null : validator.apply(v);
		if (problem != null) { error = problem; return; }
		onOk.accept(v);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		int cw = cw(), ch = 118;
		int cx = (width - cw) / 2, cy = (height - ch) / 2;
		Theme.panel(g, cx, cy, cw, ch);
		g.fill(cx, cy, cx + cw, cy + 26, Theme.PANEL_2);
		g.fill(cx, cy + 26, cx + cw, cy + 27, Theme.BORDER);
		g.text(font, getTitle(), cx + 12, cy + 9, Theme.TEXT, false);
		g.text(font, label, cx + 12, cy + 35, Theme.MUTED, false);
		if (!error.isEmpty()) g.text(font, Theme.fit(font, error, cw - 24), cx + 12, cy + 72, Theme.DANGER, false);
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.isConfirmation()) { submit(); return true; }
		if (e.isEscape()) { onClose(); return true; }
		return super.keyPressed(e);
	}

	/** Checks a single file/folder name. */
	public static String checkName(String name) {
		if (name.isEmpty()) return "Type a name.";
		if (name.contains("/") || name.contains("\\")) return "A name can't contain / or \\.";
		if (name.equals(".") || name.equals("..")) return "That name isn't allowed.";
		for (char c : name.toCharArray()) if (c < 32 || "<>:\"|?*".indexOf(c) >= 0) return "A name can't contain < > : \" | ? *";
		return null;
	}
}
