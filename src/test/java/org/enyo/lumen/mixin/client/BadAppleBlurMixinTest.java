package org.enyo.lumen.mixin.client;

import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import static org.junit.jupiter.api.Assertions.*;

class BadAppleBlurMixinTest {
    @Test void tinyResizeKeepsEveryBlurLevelValid() throws Exception {
        for (int[] size : new int[][] {{160, 28}, {1, 1}, {0, 0}, {2560, 1440}}) {
            for (int level = 0; level < 6; level++) {
                int width = size[0] >> level, height = size[1] >> level;
                var args = new TextureArgs(new Object[] {"blur", 15, "format", width, height, 1, 1});
                var method = BadAppleBlurMixin.class.getDeclaredMethod("lumen$validBlurDimensions", Args.class);
                method.setAccessible(true);
                method.invoke(new BadAppleBlurMixin() {}, args);
                assertEquals(Math.max(1, width), (int) args.get(3));
                assertEquals(Math.max(1, height), (int) args.get(4));
                assertEquals(15, (int) args.get(1));
                assertEquals(1, (int) args.get(5));
                assertEquals(1, (int) args.get(6));
            }
        }
    }

    private static final class TextureArgs extends Args {
        TextureArgs(Object[] values) { super(values); }
        @Override public <T> void set(int index, T value) { values[index] = value; }
        @Override public void setAll(Object... values) { System.arraycopy(values, 0, this.values, 0, values.length); }
    }
}
