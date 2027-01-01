package app.voicesender;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.view.View;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Draws the loudness of an audio file as bars, filled as it plays. */
class WaveView extends View {
    static final int BARS = 48;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] levels = new float[BARS];
    private float played;

    WaveView(Context context) {
        super(context);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void setLevels(float[] values) {
        levels = values;
        invalidate();
    }

    void setPlayed(float fraction) {
        played = fraction;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float step = (float) getWidth() / BARS;
        float middle = getHeight() / 2f;
        paint.setStrokeWidth(step * 0.45f);
        for (int i = 0; i < BARS; i++) {
            paint.setColor(i < played * BARS ? 0xFFC8A96A : 0xFF566058);
            float half = Math.max(1f, levels[i] * (middle - step));
            float x = step * i + step / 2;
            canvas.drawLine(x, middle - half, x, middle + half, paint);
        }
    }

    /** Decodes the file and returns the peak of each slice, from 0 to 1. Run off the screen thread. */
    static float[] read(Context context, Uri uri) throws Exception {
        float[] peaks = new float[BARS];
        MediaExtractor source = new MediaExtractor();
        MediaCodec codec = null;
        try {
            source.setDataSource(context, uri, null);
            MediaFormat format = null;
            for (int i = 0; i < source.getTrackCount(); i++) {
                MediaFormat f = source.getTrackFormat(i);
                if (f.getString(MediaFormat.KEY_MIME).startsWith("audio/")) {
                    source.selectTrack(i);
                    format = f;
                    break;
                }
            }
            if (format == null) return peaks;
            long duration = Math.max(1, format.getLong(MediaFormat.KEY_DURATION));
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            long deadline = System.currentTimeMillis() + 8000;  // very long files stop early
            while (System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        int size = source.readSampleData(codec.getInputBuffer(in), 0);
                        if (size < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, source.getSampleTime(), 0);
                            source.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 5000);
                if (out >= 0) {
                    ByteBuffer data = codec.getOutputBuffer(out);
                    data.position(info.offset);
                    data.limit(info.offset + info.size);
                    ShortBuffer pcm = data.order(ByteOrder.nativeOrder()).asShortBuffer();
                    // One decoded buffer can cover several bars, so place each sample by its own time
                    MediaFormat decoded = codec.getOutputFormat();
                    int channels = decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    long rate = decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    for (int i = 0; pcm.hasRemaining(); i++) {
                        float level = Math.abs((int) pcm.get()) / 32768f;
                        long time = info.presentationTimeUs + (i / channels) * 1_000_000L / rate;
                        int bar = (int) Math.min(BARS - 1, Math.max(0, time * BARS / duration));
                        peaks[bar] = Math.max(peaks[bar], level);
                    }
                    codec.releaseOutputBuffer(out, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
        } finally {
            if (codec != null) codec.release();
            source.release();
        }
        float loudest = 0.01f;
        for (float p : peaks) loudest = Math.max(loudest, p);
        for (int i = 0; i < BARS; i++) peaks[i] /= loudest;
        return peaks;
    }
}
