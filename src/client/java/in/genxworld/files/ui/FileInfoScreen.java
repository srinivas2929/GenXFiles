package in.genxworld.files.ui;

import com.mojang.blaze3d.platform.NativeImage;
import in.genxworld.files.editor.Language;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Images get a preview; other binary files get details. Both can be downloaded or replaced. */
public class FileInfoScreen extends BaseScreen {
	private static int counter;
	private final FileManagerScreen manager;
	private final String path;
	private final byte[] data;
	private final long modified;
	private Identifier texture;
	private int imgW, imgH;
	private String imageError;

	public FileInfoScreen(FileManagerScreen manager, String path, byte[] data, long modified) {
		super(manager, Paths.name(path));
		this.manager = manager;
		this.path = path;
		this.data = data;
		this.modified = modified;
		if (Language.isImage(path)) {
			try {
				NativeImage img = NativeImage.read(data);
				imgW = img.getWidth();
				imgH = img.getHeight();
				texture = Identifier.fromNamespaceAndPath("genxfiles", "preview/" + (counter++));
				net.minecraft.client.Minecraft.getInstance().getTextureManager().register(texture, new DynamicTexture(() -> "genxfiles preview", img));
			} catch (Exception e) {
				imageError = "Can't preview this image (" + e.getMessage() + ")";
			}
		}
	}

	@Override
	protected void init() {
		super.init();
		int y = height - 30;
		int x = width - 12;
		x -= 70; addRenderableWidget(new FlatButton(x, y, 70, 20, "Close", FlatButton.Kind.NORMAL, this::onClose));
		x -= 76; addRenderableWidget(new FlatButton(x, y, 70, 20, "Replace", FlatButton.Kind.NORMAL,
				() -> minecraft.gui.setScreen(new UploadScreen(manager, Paths.parent(path), path))).tip("Upload a file from your computer in place of this one"));
		x -= 6 + 80; addRenderableWidget(new FlatButton(x, y, 80, 20, "Download", FlatButton.Kind.PRIMARY, () -> {
			Transfers.download(this, path, null);
		}).tip("Save a copy to .minecraft/genxfiles/downloads"));
		if (texture == null && EditorScreen.looksLikeText(data)) {
			x -= 6 + 90;
			addRenderableWidget(new FlatButton(x, y, 90, 20, "Open as text", FlatButton.Kind.NORMAL,
					() -> minecraft.gui.setScreen(new EditorScreen(manager, path, data, modified))));
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		header(g, Paths.name(path), path);
		int top = 40, bottom = height - 40;
		if (texture != null) {
			int maxW = width - 24, maxH = bottom - top - 16;
			double scale = Math.min(maxW / (double) imgW, maxH / (double) imgH);
			if (scale > 1) scale = Math.max(1, Math.floor(scale));
			int dw = Math.max(1, (int) (imgW * scale)), dh = Math.max(1, (int) (imgH * scale));
			int dx = (width - dw) / 2, dy = top + (maxH - dh) / 2;
			// checkerboard for transparency
			int cs = 8;
			for (int yy = dy; yy < dy + dh; yy += cs) for (int xx = dx; xx < dx + dw; xx += cs) {
				boolean dark = (((xx - dx) / cs) + ((yy - dy) / cs)) % 2 == 0;
				g.fill(xx, yy, Math.min(xx + cs, dx + dw), Math.min(yy + cs, dy + dh), dark ? 0xFF2A2B2F : 0xFF35363B);
			}
			g.blit(texture, dx, dy, dx + dw, dy + dh, 0f, 1f, 0f, 1f);
			g.outline(dx - 1, dy - 1, dw + 2, dh + 2, Theme.BORDER);
			g.text(font, imgW + " × " + imgH + " px · " + Theme.size(data.length) + (scale != 1 ? " · shown at " + Math.round(scale * 100) + "%" : ""),
					12, height - 24, Theme.MUTED, false);
		} else {
			int cx = width / 2, cy = (top + bottom) / 2 - 20;
			Theme.fileIcon(g, cx - 5, cy - 24, false, path);
			g.centeredText(font, imageError != null ? imageError : "This file isn't text, so it can't be edited here.", cx, cy, imageError != null ? Theme.WARN : Theme.TEXT);
			g.centeredText(font, Theme.size(data.length) + " · modified " + Theme.ago(modified), cx, cy + 14, Theme.MUTED);
			g.centeredText(font, "Download it, change it on your computer, then use Replace to upload it back.", cx, cy + 28, Theme.MUTED);
		}
		statusLine(g, height - 24, width / 2 - 40, width - 360);
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	@Override
	public void removed() {
		if (texture != null) minecraft.getTextureManager().release(texture);
		super.removed();
	}
}
