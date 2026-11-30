package org.enyo.lumen.client.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;

/**
 * Per-Font cache of prepared text. Used from the render thread only, except {@link #invalidateAll}.
 *
 * <p>Sequences are keyed by what they draw (code points plus the render-relevant part of each style run),
 * not by object identity: name tags and most GUI text build a new FormattedCharSequence every frame, and a
 * sequence that reads live state must not keep returning its first frame's glyphs.
 */
public final class PreparedTextCache {
    public static final boolean ENABLED = !Boolean.getBoolean("lumen.font.disableCache");
    private static final int MAX_STRING_ENTRIES = 1024;
    private static final int MAX_SEQUENCE_ENTRIES = 2048;
    private static final AtomicInteger GLOBAL_GENERATION = new AtomicInteger();
    private static final Set<PreparedTextCache> INSTANCES = Collections.newSetFromMap(new WeakHashMap<>());

    private int localGeneration = GLOBAL_GENERATION.get();
    private final StringKey stringProbe = new StringKey();
    private final SequenceKey sequenceProbe = new SequenceKey();
    private SequenceKey missKey;

    private final LinkedHashMap<StringKey, Font.PreparedText> stringCache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<StringKey, Font.PreparedText> eldest) {
            return size() > MAX_STRING_ENTRIES;
        }
    };

    private final LinkedHashMap<SequenceKey, Font.PreparedText> sequenceCache = new LinkedHashMap<>(512, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<SequenceKey, Font.PreparedText> eldest) {
            return size() > MAX_SEQUENCE_ENTRIES;
        }
    };

    public PreparedTextCache() {
        synchronized (INSTANCES) {
            INSTANCES.add(this);
        }
    }

    /** Marks every cache stale. Safe from any thread; each cache clears on its next use. */
    public static void invalidateAll() {
        GLOBAL_GENERATION.incrementAndGet();
    }

    /**
     * Marks every cache stale and clears them all on the render thread right away, so fonts that stop
     * drawing (after a disconnect or reload) don't keep the old text alive.
     */
    public static void invalidateAll(Executor renderThread) {
        invalidateAll();
        renderThread.execute(PreparedTextCache::sweepAll);
    }

    /** Render thread only. */
    public static void sweepAll() {
        List<PreparedTextCache> caches;
        synchronized (INSTANCES) {
            caches = new ArrayList<>(INSTANCES);
        }
        for (PreparedTextCache cache : caches) {
            cache.syncGeneration();
        }
    }

    private void syncGeneration() {
        int current = GLOBAL_GENERATION.get();
        if (localGeneration != current) {
            stringCache.clear();
            sequenceCache.clear();
            missKey = null;
            localGeneration = current;
        }
    }

    public Font.PreparedText getString(String text, float x, float y, int color, boolean dropShadow, int backgroundColor, boolean rtl) {
        syncGeneration();
        int flags = (dropShadow ? 1 : 0) | (rtl ? 2 : 0);
        stringProbe.set(text, Float.floatToRawIntBits(x), Float.floatToRawIntBits(y), color, backgroundColor, flags);
        Font.PreparedText hit = stringCache.get(stringProbe);
        stringProbe.text = null;
        return hit;
    }

    public void putString(String text, float x, float y, int color, boolean dropShadow, int backgroundColor, boolean rtl, Font.PreparedText prepared) {
        syncGeneration();
        int flags = (dropShadow ? 1 : 0) | (rtl ? 2 : 0);
        StringKey key = new StringKey();
        key.set(text, Float.floatToRawIntBits(x), Float.floatToRawIntBits(y), color, backgroundColor, flags);
        stringCache.put(key, prepared);
    }

    public Font.PreparedText getSequence(FormattedCharSequence sequence, float x, float y, int color, boolean dropShadow, boolean includeEmpty, int backgroundColor, boolean outline) {
        syncGeneration();
        int flags = (dropShadow ? 1 : 0) | (includeEmpty ? 2 : 0) | (outline ? 4 : 0);
        sequenceProbe.capture(sequence, Float.floatToRawIntBits(x), Float.floatToRawIntBits(y), color, backgroundColor, flags);
        Font.PreparedText hit = sequenceCache.get(sequenceProbe);
        missKey = hit == null ? sequenceProbe.copy() : null;
        sequenceProbe.releaseStyles();
        return hit;
    }

    /**
     * The key of the last {@link #getSequence} miss. Take it right after the miss, before preparing the text:
     * the stored key must be the content the sequence had when it was prepared, and a sequence that reads live
     * state can produce something else if walked again afterwards.
     */
    public Object takeSequenceMissKey() {
        SequenceKey key = missKey;
        missKey = null;
        return key;
    }

    public void putSequence(Object missKey, Font.PreparedText prepared) {
        syncGeneration();
        if (missKey instanceof SequenceKey key) sequenceCache.put(key, prepared);
    }

    int stringSize() {
        syncGeneration();
        return stringCache.size();
    }

    int sequenceSize() {
        syncGeneration();
        return sequenceCache.size();
    }

    private static final class StringKey {
        String text;
        int xBits;
        int yBits;
        int color;
        int backgroundColor;
        int flags;
        int hash;

        void set(String text, int xBits, int yBits, int color, int backgroundColor, int flags) {
            this.text = text;
            this.xBits = xBits;
            this.yBits = yBits;
            this.color = color;
            this.backgroundColor = backgroundColor;
            this.flags = flags;
            int h = text.hashCode();
            h = 31 * h + xBits;
            h = 31 * h + yBits;
            h = 31 * h + color;
            h = 31 * h + backgroundColor;
            h = 31 * h + flags;
            this.hash = h;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof StringKey other)) return false;
            return hash == other.hash
                    && xBits == other.xBits
                    && yBits == other.yBits
                    && color == other.color
                    && backgroundColor == other.backgroundColor
                    && flags == other.flags
                    && text.equals(other.text);
        }
    }

    /**
     * Content key: the code points, and one style per run of equal styles. Click/hover events and insertion
     * text are part of the key even though they don't change the glyphs: each prepared glyph keeps its Style,
     * and click/hover hit testing (ActiveTextCollector) reads it back from the cached PreparedText.
     */
    private static final class SequenceKey implements FormattedCharSink {
        int[] codePoints;
        int length;
        Style[] runStyles;
        int[] runStarts;
        int runCount;
        int xBits;
        int yBits;
        int color;
        int backgroundColor;
        int flags;
        int hash;

        SequenceKey() {
            this(new int[64], new Style[8], new int[8]);
        }

        private SequenceKey(int[] codePoints, Style[] runStyles, int[] runStarts) {
            this.codePoints = codePoints;
            this.runStyles = runStyles;
            this.runStarts = runStarts;
        }

        void capture(FormattedCharSequence sequence, int xBits, int yBits, int color, int backgroundColor, int flags) {
            length = 0;
            runCount = 0;
            sequence.accept(this);
            this.xBits = xBits;
            this.yBits = yBits;
            this.color = color;
            this.backgroundColor = backgroundColor;
            this.flags = flags;
            int h = 1;
            for (int i = 0; i < length; i++) h = 31 * h + codePoints[i];
            for (int r = 0; r < runCount; r++) {
                h = 31 * h + runStarts[r];
                h = 31 * h + styleHash(runStyles[r]);
            }
            h = 31 * h + length;
            h = 31 * h + xBits;
            h = 31 * h + yBits;
            h = 31 * h + color;
            h = 31 * h + backgroundColor;
            h = 31 * h + flags;
            this.hash = h;
        }

        @Override
        public boolean accept(int index, Style style, int codePoint) {
            if (length == codePoints.length) codePoints = Arrays.copyOf(codePoints, length * 2);
            if (runCount == 0 || !sameStyle(runStyles[runCount - 1], style)) {
                if (runCount == runStyles.length) {
                    runStyles = Arrays.copyOf(runStyles, runCount * 2);
                    runStarts = Arrays.copyOf(runStarts, runCount * 2);
                }
                runStyles[runCount] = style;
                runStarts[runCount] = length;
                runCount++;
            }
            codePoints[length++] = codePoint;
            return true;
        }

        void releaseStyles() {
            Arrays.fill(runStyles, 0, runCount, null);
        }

        SequenceKey copy() {
            SequenceKey key = new SequenceKey(Arrays.copyOf(codePoints, length), Arrays.copyOf(runStyles, runCount), Arrays.copyOf(runStarts, runCount));
            key.length = length;
            key.runCount = runCount;
            key.xBits = xBits;
            key.yBits = yBits;
            key.color = color;
            key.backgroundColor = backgroundColor;
            key.flags = flags;
            key.hash = hash;
            return key;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof SequenceKey other)) return false;
            if (hash != other.hash || length != other.length || runCount != other.runCount
                    || xBits != other.xBits || yBits != other.yBits || color != other.color
                    || backgroundColor != other.backgroundColor || flags != other.flags) {
                return false;
            }
            if (!Arrays.equals(codePoints, 0, length, other.codePoints, 0, length)) return false;
            if (!Arrays.equals(runStarts, 0, runCount, other.runStarts, 0, runCount)) return false;
            for (int r = 0; r < runCount; r++) {
                if (!sameStyle(runStyles[r], other.runStyles[r])) return false;
            }
            return true;
        }

        private static boolean sameStyle(Style a, Style b) {
            if (a == b) return true;
            return a.isBold() == b.isBold()
                    && a.isItalic() == b.isItalic()
                    && a.isUnderlined() == b.isUnderlined()
                    && a.isStrikethrough() == b.isStrikethrough()
                    && a.isObfuscated() == b.isObfuscated()
                    && Objects.equals(a.getColor(), b.getColor())
                    && Objects.equals(a.getShadowColor(), b.getShadowColor())
                    && Objects.equals(a.getFont(), b.getFont())
                    && Objects.equals(a.getInsertion(), b.getInsertion())
                    && Objects.equals(a.getClickEvent(), b.getClickEvent())
                    && Objects.equals(a.getHoverEvent(), b.getHoverEvent());
        }

        private static int styleHash(Style s) {
            int h = (s.isBold() ? 1 : 0) | (s.isItalic() ? 2 : 0) | (s.isUnderlined() ? 4 : 0)
                    | (s.isStrikethrough() ? 8 : 0) | (s.isObfuscated() ? 16 : 0);
            h = 31 * h + Objects.hashCode(s.getColor());
            h = 31 * h + Objects.hashCode(s.getShadowColor());
            h = 31 * h + Objects.hashCode(s.getFont());
            // Hover events stay out of the hash (equals still checks them): item tooltips can be costly to hash.
            h = 31 * h + Objects.hashCode(s.getInsertion());
            h = 31 * h + Objects.hashCode(s.getClickEvent());
            return h;
        }
    }
}
