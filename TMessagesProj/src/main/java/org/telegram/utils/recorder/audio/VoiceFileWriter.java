/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.telegram.utils.recorder.audio;

import androidx.annotation.NonNull;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Writes 48 kHz mono PCM into an Ogg/Opus voice file with the recorder's own encoder. */
public final class VoiceFileWriter implements Closeable {

    public static final int SAMPLE_RATE = AudioCapture.SAMPLE_RATE;

    private final ByteBuffer frame = ByteBuffer.allocateDirect(AudioCapture.FRAME_BYTES).order(ByteOrder.nativeOrder());
    private AudioRecorderNative encoder;

    public VoiceFileWriter(@NonNull File file) throws IOException {
        encoder = AudioRecorderNative.create(file, SAMPLE_RATE, null, 0, -1);
        if (encoder == null) {
            throw new IOException("Opus encoder is unavailable");
        }
    }

    public void write(@NonNull short[] samples) throws IOException {
        for (short sample : samples) {
            frame.putShort(sample);
            if (!frame.hasRemaining()) {
                encode();
            }
        }
    }

    private void encode() throws IOException {
        final int length = frame.position();
        frame.flip();
        if (encoder.writeFrame(frame, length) == 0) {
            throw new IOException("Opus encoding failed");
        }
        frame.clear();
    }

    /** Completes the file. Without it {@link #close()} leaves an unfinished one. */
    public void finish() throws IOException {
        if (frame.position() > 0) {
            encode();
        }
        if (!encoder.finish()) {
            throw new IOException("Unable to finalize the voice file");
        }
    }

    @Override
    public void close() {
        if (encoder != null) {
            encoder.recycle();
            encoder = null;
        }
    }

    public static byte[] waveform(@NonNull File file) {
        return AudioRecorderNative.getWaveform(file.getAbsolutePath());
    }
}
