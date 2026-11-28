package in.genxworld.files.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** A question with a few answers. Esc = the last option (usually Cancel). */
public class ConfirmScreen extends BaseScreen {
	public record Option(String label, FlatButton.Kind kind, Runnable action) {}

	private final String message;
	private final List<Option> options;
	private List<FormattedCharSequence> wrapped;

	public ConfirmScreen(Screen parent, String title, String message, List<Option> options) {
		super(parent, title);
		this.message = message;
		this.options = options;
	}

	private int cardW() { return Math.min(360, width - 40); }

	@Override
	protected void init() {
		super.init();
		int cw = cardW();
		wrapped = font.split(Component.literal(message), cw - 24);
		int ch = 40 + wrapped.size() * 11 + 34;
		int cx = (width - cw) / 2, cy = (height - ch) / 2;
		int bw = Math.min(110, (cw - 24 - (options.size() - 1) * 6) / options.size());
		int bx = cx + cw - 12 - options.size() * bw - (options.size() - 1) * 6;
		for (Option o : options) {
			addRenderableWidget(new FlatButton(bx, cy + ch - 30, bw, 20, o.label(), o.kind(), o.action()));
			bx += bw + 6;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		int cw = cardW();
		int ch = 40 + wrapped.size() * 11 + 34;
		int cx = (width - cw) / 2, cy = (height - ch) / 2;
		Theme.panel(g, cx, cy, cw, ch);
		g.fill(cx, cy, cx + cw, cy + 26, Theme.PANEL_2);
		g.fill(cx, cy + 26, cx + cw, cy + 27, Theme.BORDER);
		g.text(font, getTitle(), cx + 12, cy + 9, Theme.TEXT, false);
		int ty = cy + 36;
		for (FormattedCharSequence line : wrapped) {
			g.text(font, line, cx + 12, ty, Theme.MUTED, false);
			ty += 11;
		}
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.isEscape()) { options.get(options.size() - 1).action().run(); return true; }
		return super.keyPressed(e);
	}
}
