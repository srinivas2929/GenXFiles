package in.genxworld.files.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** Flat button used everywhere instead of the stone vanilla one. */
public class FlatButton extends AbstractButton {
	public enum Kind { NORMAL, PRIMARY, DANGER, GHOST }

	private final Runnable action;
	private final Kind kind;

	public FlatButton(int x, int y, int w, int h, String label, Kind kind, Runnable action) {
		super(x, y, w, h, Component.literal(label));
		this.kind = kind;
		this.action = action;
	}

	public static FlatButton of(int x, int y, int w, String label, Runnable action) {
		return new FlatButton(x, y, w, 18, label, Kind.NORMAL, action);
	}

	public FlatButton kind(Kind k) {
		FlatButton b = new FlatButton(getX(), getY(), getWidth(), getHeight(), getMessage().getString(), k, action);
		b.active = this.active;
		return b;
	}

	public FlatButton tip(String text) {
		setTooltip(Tooltip.create(Component.literal(text)));
		return this;
	}

	public FlatButton enabled(boolean on) {
		this.active = on;
		return this;
	}

	@Override
	public void onPress(InputWithModifiers input) {
		if (active) action.run();
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		boolean hover = active && isHoveredOrFocused();
		int bg, border, text;
		switch (kind) {
			case PRIMARY -> { bg = hover ? Theme.ACCENT_HOVER : Theme.ACCENT; border = bg; text = 0xFFFFFFFF; }
			case DANGER -> { bg = hover ? 0xFF5C2B2B : 0xFF3D2627; border = hover ? Theme.DANGER : 0xFF6B3536; text = 0xFFFF8A84; }
			case GHOST -> { bg = hover ? Theme.PANEL_2 : 0x00000000; border = hover ? Theme.BORDER : 0x00000000; text = hover ? Theme.TEXT : Theme.MUTED; }
			default -> { bg = hover ? 0xFF3A3D43 : Theme.PANEL_2; border = hover ? 0xFF5A5D63 : Theme.BORDER; text = Theme.TEXT; }
		}
		if (!active) { bg = Theme.PANEL; border = Theme.BORDER; text = Theme.FAINT; }
		int x = getX(), y = getY(), w = getWidth(), h = getHeight();
		if ((bg >>> 24) != 0) g.fill(x, y, x + w, y + h, bg);
		if ((border >>> 24) != 0) g.outline(x, y, w, h, border);
		var font = Minecraft.getInstance().font;
		String label = Theme.fit(font, getMessage().getString(), w - 6);
		g.text(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2 + 1, text, false);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
