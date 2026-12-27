package com.gmalvestiti.minecraft.liteconfig.platform;

import com.mojang.serialization.MapCodec;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Translatable contents whose plain-text form is a single line.
 *
 * <p>Minecraft logs a disconnect reason through {@code getString()}, which uses the plain visit.
 * The screen uses the styled visit, so line breaks stay on screen and only the log is collapsed.
 */
final class SingleLineLogContents implements ComponentContents {

    private static final Pattern WHITESPACE = Pattern.compile("\\s++");

    private final TranslatableContents delegate;

    SingleLineLogContents(TranslatableContents delegate) {
        this.delegate = delegate;
    }

    @Override
    public <T> Optional<T> visit(FormattedText.StyledContentConsumer<T> consumer, Style style) {
        return delegate.visit(consumer, style);
    }

    @Override
    public <T> Optional<T> visit(FormattedText.ContentConsumer<T> consumer) {
        return delegate.visit(text -> consumer.accept(singleLine(text)));
    }

    private static String singleLine(String text) {
        return WHITESPACE.matcher(text)
            .replaceAll(run -> run.group().indexOf('\n') < 0 ? run.group() : " ");
    }

    @Override
    public MapCodec<? extends ComponentContents> codec() {
        return delegate.codec();
    }
}
