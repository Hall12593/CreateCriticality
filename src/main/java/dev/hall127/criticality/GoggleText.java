package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.List;
import java.util.Optional;

/** Keeps what Engineer's Goggles say narrow enough to read: a long line becomes several. Client side only. */
final class GoggleText {

    /** Widest a line may be, in GUI pixels. */
    private static final int WIDTH = 220;
    private static final String INDENT = "    ";

    private GoggleText() {}

    /** Breaks the long lines of a finished tooltip, each piece keeping its colours. Always true, as the caller returns. */
    static boolean wrap(List<Component> tooltip) {
        return wrap(tooltip, WIDTH);
    }

    /** The same, with no more than this much room across. */
    static boolean wrap(List<Component> tooltip, int room) {
        int most = Math.min(WIDTH, room);
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < tooltip.size(); i++) {
            if (font.width(tooltip.get(i)) <= most) continue;
            List<FormattedText> pieces = font.getSplitter().splitLines(tooltip.get(i), most - font.width(INDENT), Style.EMPTY);
            tooltip.remove(i);
            for (int n = 0; n < pieces.size(); n++) {
                MutableComponent line = Component.literal(n == 0 ? "" : INDENT);
                pieces.get(n).visit((style, text) -> {
                    line.append(Component.literal(text).withStyle(style));
                    return Optional.empty();
                }, Style.EMPTY);
                tooltip.add(i + n, line);
            }
            i += pieces.size() - 1;
        }
        return true;
    }
}
