package org.enyo.lumen.client.render;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PreparedTextCacheTest {
    private static Font.PreparedText stub() {
        return new Font.PreparedText() {
            @Override
            public void visit(Font.GlyphVisitor visitor) { }

            @Override
            public ScreenRectangle bounds() {
                return null;
            }
        };
    }

    /** Same order as FontCacheMixin: look up, take the miss key, prepare, store. */
    private static void putSequence(PreparedTextCache cache, FormattedCharSequence sequence, float x, float y, int color,
                                    boolean dropShadow, boolean includeEmpty, int backgroundColor, boolean outline,
                                    Font.PreparedText prepared) {
        assertNull(cache.getSequence(sequence, x, y, color, dropShadow, includeEmpty, backgroundColor, outline));
        cache.putSequence(cache.takeSequenceMissKey(), prepared);
    }

    @Test
    void stringKeyMatchesByValueAndDistinguishesParameters() {
        PreparedTextCache cache = new PreparedTextCache();
        Font.PreparedText a = stub();
        Font.PreparedText b = stub();
        cache.putString("hello", 1.5f, 2.0f, 0xffffffff, true, 0, false, a);
        cache.putString("hello", 1.5f, 2.0f, 0xffffffff, false, 0, false, b);

        assertSame(a, cache.getString(new String("hello"), 1.5f, 2.0f, 0xffffffff, true, 0, false));
        assertSame(b, cache.getString("hello", 1.5f, 2.0f, 0xffffffff, false, 0, false));
        assertNull(cache.getString("hello", 1.5f, 2.0f, 0xffffffff, true, 0, true));
        assertNull(cache.getString("hello", 2.5f, 2.0f, 0xffffffff, true, 0, false));
        assertNull(cache.getString("hello", 1.5f, 2.0f, 0xff000000, true, 0, false));
        assertNull(cache.getString("hello", 1.5f, 2.0f, 0xffffffff, true, 0x40000000, false));
    }

    private static FormattedCharSequence text(String s, Style style) {
        return FormattedCharSequence.forward(s, style);
    }

    @Test
    void sequenceKeyMatchesByContentNotIdentity() {
        PreparedTextCache cache = new PreparedTextCache();
        Font.PreparedText a = stub();
        putSequence(cache, text("Bot_42", Style.EMPTY), -10f, 0f, -1, false, false, 0, false, a);

        assertSame(a, cache.getSequence(text("Bot_42", Style.EMPTY), -10f, 0f, -1, false, false, 0, false));
        assertNull(cache.getSequence(text("Bot_43", Style.EMPTY), -10f, 0f, -1, false, false, 0, false));
        assertNull(cache.getSequence(text("Bot_42", Style.EMPTY.withBold(true)), -10f, 0f, -1, false, false, 0, false));
        assertNull(cache.getSequence(text("Bot_42", Style.EMPTY.withColor(0xff0000)), -10f, 0f, -1, false, false, 0, false));
    }

    @Test
    void clickAndInsertionAreKeyed() {
        // Prepared glyphs keep their Style and click/hover hit testing reads it from the PreparedText, so text that
        // looks the same but links elsewhere must not share an entry.
        PreparedTextCache cache = new PreparedTextCache();
        Style acceptA = Style.EMPTY.withClickEvent(new ClickEvent.RunCommand("/tpaccept A"));
        Font.PreparedText a = stub();
        putSequence(cache, text("[Accept]", acceptA), 0f, 0f, -1, false, false, 0, false, a);

        assertSame(a, cache.getSequence(text("[Accept]", Style.EMPTY.withClickEvent(new ClickEvent.RunCommand("/tpaccept A"))), 0f, 0f, -1, false, false, 0, false));
        assertNull(cache.getSequence(text("[Accept]", Style.EMPTY.withClickEvent(new ClickEvent.RunCommand("/tpaccept B"))), 0f, 0f, -1, false, false, 0, false));
        assertNull(cache.getSequence(text("[Accept]", Style.EMPTY), 0f, 0f, -1, false, false, 0, false));
        assertNull(cache.getSequence(text("[Accept]", acceptA.withInsertion("x")), 0f, 0f, -1, false, false, 0, false));
    }

    @Test
    void mutableSequenceIsNotServedStale() {
        PreparedTextCache cache = new PreparedTextCache();
        StringBuilder live = new StringBuilder("10");
        FormattedCharSequence timer = sink -> FormattedCharSequence.forward(live.toString(), Style.EMPTY).accept(sink);
        putSequence(cache, timer, 0f, 0f, -1, false, false, 0, false, stub());
        live.setLength(0);
        live.append("9");
        assertNull(cache.getSequence(timer, 0f, 0f, -1, false, false, 0, false));
    }

    @Test
    void storedKeyIsContentAtLookupNotAfterPrepare() {
        PreparedTextCache cache = new PreparedTextCache();
        StringBuilder live = new StringBuilder("A");
        FormattedCharSequence liveText = sink -> FormattedCharSequence.forward(live.toString(), Style.EMPTY).accept(sink);
        Font.PreparedText preparedFromA = stub();

        assertNull(cache.getSequence(liveText, 0f, 0f, -1, false, false, 0, false));
        Object key = cache.takeSequenceMissKey();
        live.setLength(0);
        live.append("B"); // state moves on while the text is being prepared
        cache.putSequence(key, preparedFromA);

        assertSame(preparedFromA, cache.getSequence(text("A", Style.EMPTY), 0f, 0f, -1, false, false, 0, false));
        assertNull(cache.getSequence(text("B", Style.EMPTY), 0f, 0f, -1, false, false, 0, false));
    }

    @Test
    void missKeyIsOnlyHandedOutOnce() {
        PreparedTextCache cache = new PreparedTextCache();
        putSequence(cache, text("x", Style.EMPTY), 0f, 0f, -1, false, false, 0, false, stub());
        assertNull(cache.takeSequenceMissKey());
        assertNotNull(cache.getSequence(text("x", Style.EMPTY), 0f, 0f, -1, false, false, 0, false));
        assertNull(cache.takeSequenceMissKey());
    }

    @Test
    void sequenceKeyDistinguishesOutlineFlag() {
        PreparedTextCache cache = new PreparedTextCache();
        FormattedCharSequence seq1 = text("a", Style.EMPTY);
        FormattedCharSequence seq2 = text("b", Style.EMPTY);
        Font.PreparedText normal = stub();
        Font.PreparedText outline = stub();

        putSequence(cache, seq1, -10f, 0f, 0xffffffff, false, false, 0x40000000, false, normal);
        putSequence(cache, seq1, -10f, 0f, 0xffffffff, false, false, 0x40000000, true, outline);

        assertSame(normal, cache.getSequence(seq1, -10f, 0f, 0xffffffff, false, false, 0x40000000, false));
        assertSame(outline, cache.getSequence(seq1, -10f, 0f, 0xffffffff, false, false, 0x40000000, true));
        assertNull(cache.getSequence(seq2, -10f, 0f, 0xffffffff, false, false, 0x40000000, false));
        assertNull(cache.getSequence(seq1, -10f, 0f, 0xffffffff, false, true, 0x40000000, false));
    }

    @Test
    void invalidateAllClearsEveryCacheInstance() {
        PreparedTextCache first = new PreparedTextCache();
        PreparedTextCache second = new PreparedTextCache();
        FormattedCharSequence seq = sink -> true;
        first.putString("a", 0, 0, -1, false, 0, false, stub());
        putSequence(second, seq, 0, 0, -1, false, false, 0, false, stub());

        PreparedTextCache.invalidateAll();

        assertNull(first.getString("a", 0, 0, -1, false, 0, false));
        assertNull(second.getSequence(seq, 0, 0, -1, false, false, 0, false));
        assertEquals(0, first.stringSize());
        assertEquals(0, second.sequenceSize());
    }

    @Test
    void evictsLeastRecentlyUsedEntriesAtCapacity() {
        PreparedTextCache cache = new PreparedTextCache();
        for (int i = 0; i < 1200; i++) {
            cache.putString("line-" + i, 0, 0, -1, false, 0, false, stub());
        }
        assertEquals(1024, cache.stringSize());
        assertNull(cache.getString("line-0", 0, 0, -1, false, 0, false));
        assertNotNull(cache.getString("line-1199", 0, 0, -1, false, 0, false));
    }
}
