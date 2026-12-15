package com.gmalvestiti.minecraft.liteconfig.platform;

import com.mojang.serialization.MapCodec;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.Optional;

/**
 * Translatable contents whose plain-text form is a single line.
 *
 * <p>Minecraft logs a disconnect reason through {@code getString()}, which uses the plain visit.
 * The screen uses the styled visit, so line breaks stay on screen and only the log is collapsed.
 */
final class SingleLineLogContents implements ComponentContents {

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
        return delegate.visit(text -> consumer.accept(text.replaceAll("\\s*\\n+\\s*", " ")));
    }

    //? if >=1.21.11 {
    @Override
    public MapCodec<? extends ComponentContents> codec() {
        return delegate.codec();
    }
    //?} else {
    /*@Override
    public Type<?> type() {
        return delegate.type();
    }
    *///?}
}
