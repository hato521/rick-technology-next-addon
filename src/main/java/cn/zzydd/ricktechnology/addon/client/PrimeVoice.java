package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.prime.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.sounds.SoundSource;
import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.*;

/** Each actor has its own sound source. The dialogue reads this same instance until the mixer finishes it. */
final class PrimeVoice extends AbstractTickableSoundInstance {
    final PrimeActor actor;
    final PrimeScript cue;
    private final int offset;
    PrimeVoice(PrimeActor actor, PrimeScript cue, int offset) {
        super(net.minecraftforge.registries.ForgeRegistries.SOUND_EVENTS.getValue(PrimeInvitation.soundId(cue.sound)), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.actor = actor;
        this.cue = cue;
        this.offset = offset;
        updatePosition();
    }
    private void updatePosition() {
        var owner = cue.playerVoice() ? actor.level().getPlayerByUUID(actor.owner()) : null;
        var speaker = owner == null ? actor : owner;
        x = speaker.getX(); y = speaker.getEyeY(); z = speaker.getZ();
    }
    @Override public void tick() {
        if (actor.isRemoved() || actor.level() != Minecraft.getInstance().level) stop();
        else updatePosition();
    }
    // Forge's patched SoundInstance provides this extension at runtime. The bundled compile stub is vanilla.
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary library, Sound sound, boolean looping) {
        return library.getStream(sound.getPath(), false).thenApply(stream -> {
            if (offset <= 0) return stream;
            try {
                AudioFormat format = stream.getFormat();
                int bytes = Math.round(offset * format.getFrameRate() / 20) * format.getFrameSize();
                ByteBuffer buffer = stream.read(bytes);
                if (buffer.remaining() <= bytes) return stream;
                buffer.position(buffer.position() + bytes);
                return new AudioStream() {
                    ByteBuffer remainder = buffer;
                    @Override public AudioFormat getFormat() { return format; }
                    @Override public ByteBuffer read(int length) throws IOException {
                        if (remainder == null) return stream.read(length);
                        var first = remainder; remainder = null; return first;
                    }
                    @Override public void close() throws IOException { stream.close(); }
                };
            } catch (IOException error) {
                try { stream.close(); } catch (IOException suppressed) { error.addSuppressed(suppressed); }
                throw new CompletionException(error);
            }
        });
    }
}
