package in.genxworld.files.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Raw bytes on the plugin channel genxreload:files (the format is defined by GenXReload's FileBridge). */
public record FilesPayload(byte[] data) implements CustomPacketPayload {
	public static final Identifier ID = Identifier.fromNamespaceAndPath("genxreload", "files");
	public static final CustomPacketPayload.Type<FilesPayload> TYPE = new CustomPacketPayload.Type<>(ID);
	public static final StreamCodec<FriendlyByteBuf, FilesPayload> CODEC = StreamCodec.ofMember(
			(payload, buf) -> buf.writeBytes(payload.data()),
			buf -> {
				byte[] b = new byte[buf.readableBytes()];
				buf.readBytes(b);
				return new FilesPayload(b);
			});

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
