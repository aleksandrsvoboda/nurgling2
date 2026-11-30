package nurgling.widgets.popout;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/** Turns the RGBA8 rows read back from the GPU into the RGB ints of a Java2D image. */
public final class PopoutPixels {
    private PopoutPixels() {}

    /**
     * @param src  w*h RGBA8 pixels, in bytes R, G, B, A
     * @param dst  at least w*h ints, written as 0xRRGGBB
     * @param flip true when src holds the bottom row first, as a read-back render target does
     */
    public static void rgbaToRgb(ByteBuffer src, int w, int h, int[] dst, boolean flip) {
        IntBuffer ib = src.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        for(int y = 0; y < h; y++) {
            int sy = flip ? (h - 1 - y) : y;
            int off = y * w;
            ib.position(sy * w);
            ib.get(dst, off, w);
            for(int i = off, e = off + w; i < e; i++) {
                int v = dst[i];
                /* Little-endian RGBA bytes read as an int are 0xAABBGGRR. */
                dst[i] = ((v & 0xff) << 16) | (v & 0xff00) | ((v >>> 16) & 0xff);
            }
        }
    }
}
