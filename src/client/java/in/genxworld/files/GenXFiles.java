package in.genxworld.files;

import com.mojang.blaze3d.platform.InputConstants;
import in.genxworld.files.net.FilesClient;
import in.genxworld.files.net.FilesPayload;
import in.genxworld.files.ui.FileManagerScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ServerboundPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.nio.file.Path;

public class GenXFiles implements ClientModInitializer {
	public static final String MOD_ID = "genxfiles";
	public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
	public static KeyMapping openKey;
	private static boolean openNextTick;

	@Override
	public void onInitializeClient() {
		PayloadTypeRegistry.serverboundPlay().register(FilesPayload.TYPE, FilesPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(FilesPayload.TYPE, FilesPayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(FilesPayload.TYPE, (payload, context) -> FilesClient.get().handle(payload.data()));

		ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> {
			FilesClient.get().reset();
			if (canSend()) connect();
		});
		ServerboundPlayChannelEvents.REGISTER.register((listener, sender, client, channels) -> {
			if (channels.contains(FilesPayload.ID) && FilesClient.get().state() == FilesClient.State.NONE) client.execute(GenXFiles::connect);
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> FilesClient.get().reset());

		openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.genxfiles.open", InputConstants.KEY_F8, CATEGORY));

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(
				ClientCommands.literal("genxfiles").executes(ctx -> {
					openNextTick = true;
					return 1;
				})));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openKey.consumeClick()) open(client);
			if (openNextTick) {
				openNextTick = false;
				open(client);
			}
			FilesClient.get().tick();
		});

		FilesClient.get().onNotice(msg -> {
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null && !(mc.gui.screen() instanceof FileManagerScreen) && !(mc.gui.screen() instanceof in.genxworld.files.ui.EditorScreen)) {
				mc.gui.hud.setOverlayMessage(Component.literal("GenX Files: " + msg), false);
			}
		});
	}

	private static boolean canSend() {
		try {
			return Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(FilesPayload.TYPE);
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** Says hello again (used by "Try again"). */
	public static void reconnect() {
		FilesClient.get().reset();
		if (canSend()) connect();
	}

	private static void connect() {
		FilesClient.get().connect(data -> {
			if (canSend()) ClientPlayNetworking.send(new FilesPayload(data));
		});
	}

	public static void open(Minecraft client) {
		client.gui.setScreen(new FileManagerScreen(client.gui.screen(), ""));
	}

	/** .minecraft/genxfiles/&lt;sub&gt; — created on demand. */
	public static Path localFolder(String sub) {
		Path p = Minecraft.getInstance().gameDirectory.toPath().resolve("genxfiles").resolve(sub);
		try { java.nio.file.Files.createDirectories(p); } catch (java.io.IOException ignored) {}
		return p;
	}
}
