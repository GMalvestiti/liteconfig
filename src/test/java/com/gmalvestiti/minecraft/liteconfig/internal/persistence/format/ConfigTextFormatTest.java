package com.gmalvestiti.minecraft.liteconfig.internal.persistence.format;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigFormat;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigStorage;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.format.ConfigTextFormat;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigTextFormatTest {

    @Test
    void testWritesJsonUnderTheNamesAndCommentsThePropertyAnnotationDeclares(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.PropertyConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.PropertyConfig.class);

        storage.write(new TestFixtures.PropertyConfig());
        String written = Files.readString(tempDir.resolve("properties.json5"));
        assertTrue(written.contains("hud_scale"), "@Property(name) renames the property on disk");
        assertTrue(written.contains("Scale of the HUD overlay."));
        assertTrue(written.contains("Settings for the property fixture."));
        assertTrue(written.contains("max_depth"), "nested objects are renamed too");
    }

    @Test
    void testRoundTripsJsonThroughTheRenamedProperties(@TempDir Path tempDir) {
        ConfigStorage<TestFixtures.PropertyConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.PropertyConfig.class);
        TestFixtures.PropertyConfig written = new TestFixtures.PropertyConfig();
        written.hudScale = 9;
        written.section.maxDepth = 11;

        storage.write(written);
        TestFixtures.PropertyConfig read = storage.read();

        assertEquals(9, read.hudScale);
        assertEquals(11, read.section.maxDepth);
    }

    @Test
    void testWritesTomlForTypesThatDeclareIt(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.TomlConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.TomlConfig.class);

        storage.write(new TestFixtures.TomlConfig());
        String written = Files.readString(tempDir.resolve("toml-fixture.toml"));
        assertTrue(written.contains("#A TOML-backed fixture."), "the class comment heads the file");
        assertTrue(written.contains("How loud, from 0 to 10."));
        assertTrue(written.contains("volume = 5"), "an integer field must not be written as a float");
        assertFalse(written.contains("volume = 5.0"));
        assertTrue(written.contains("display_name = \"player\""));
        assertTrue(written.contains("[section]"), "nested objects become tables");
    }

    @Test
    void testRoundTripsToml(@TempDir Path tempDir) {
        ConfigStorage<TestFixtures.TomlConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.TomlConfig.class);
        TestFixtures.TomlConfig written = new TestFixtures.TomlConfig();
        written.volume = 8;
        written.displayName = "steve";
        written.tags.add("c");
        written.section.ratio = 0.25;
        written.section.enabled = false;

        storage.write(written);
        TestFixtures.TomlConfig read = storage.read();

        assertEquals(8, read.volume);
        assertEquals("steve", read.displayName);
        assertEquals(List.of("a", "b", "c"), read.tags);
        assertEquals(0.25, read.section.ratio);
        assertFalse(read.section.enabled);
    }

    @Test
    void testRejectsNullTomlFieldInsteadOfDroppingIt(@TempDir Path tempDir) {
        ConfigStorage<TestFixtures.TomlConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.TomlConfig.class);
        TestFixtures.TomlConfig written = new TestFixtures.TomlConfig();
        written.displayName = null;

        LiteConfigException failure = assertThrows(LiteConfigException.class, () -> storage.write(written));
        assertEquals(ConfigError.IO_SAVE_FAILURE, failure.error());
    }

    @Test
    void testRoundTripsIntegerAtTheTypeBoundary(@TempDir Path tempDir) {
        ConfigStorage<TestFixtures.TomlConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.TomlConfig.class);
        TestFixtures.TomlConfig written = new TestFixtures.TomlConfig();
        written.volume = Integer.MIN_VALUE;

        storage.write(written);
        TestFixtures.TomlConfig read = storage.read();

        assertEquals(Integer.MIN_VALUE, read.volume);
    }

    @Test
    void testRejectsIntegerBeyondLongRangeInsteadOfTruncatingIt() {
        JsonObject tree = new JsonObject();
        tree.add("value", new JsonPrimitive(new BigInteger("18446744073709551616")));

        ConfigTextFormat format = ConfigTextFormat.of(ConfigFormat.TOML);

        assertThrows(IllegalArgumentException.class,
            () -> format.writeTree(tree, TestFixtures.TomlConfig.class));
    }

    @Test
    void testReportsMalformedTomlLikeAnyOtherUnreadableFile(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.TomlConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.TomlConfig.class);
        Files.createDirectories(tempDir);
        Files.writeString(tempDir.resolve("toml-fixture.toml"), "volume = = 3");

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            storage::read
        );
        assertEquals(ConfigError.MALFORMED_CONFIG_DATA, failure.error());
    }

    @Test
    void testRendersMultiLineCommentsAsOneJsonBlock(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.AwkwardCommentConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.AwkwardCommentConfig.class);

        storage.write(new TestFixtures.AwkwardCommentConfig());
        String written = Files.readString(tempDir.resolve("awkward-comments.json5"));

        assertTrue(written.contains("/*"), "several lines share one block comment");
        assertTrue(written.contains(" * Two lines,"));
        assertTrue(written.contains(" * so this renders as a block."));
    }

    @Test
    void testKeepsFilesReadableWhenACommentContainsABlockTerminator(@TempDir Path tempDir) {
        ConfigStorage<TestFixtures.AwkwardCommentConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.AwkwardCommentConfig.class);
        TestFixtures.AwkwardCommentConfig written = new TestFixtures.AwkwardCommentConfig();
        written.value = 42;

        storage.write(written);

        assertEquals(
            42,
            Objects.requireNonNull(storage.read()).value,
            "a comment must never be able to truncate the file it documents");
    }

    @Test
    void testCommentsOneTomlLinePerEntry(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.AwkwardCommentTomlConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.AwkwardCommentTomlConfig.class);
        TestFixtures.AwkwardCommentTomlConfig written = new TestFixtures.AwkwardCommentTomlConfig();
        written.value = 42;

        storage.write(written);
        String text = Files.readString(tempDir.resolve("awkward-comments-toml.toml"));

        assertTrue(text.contains("#Two lines,"));
        assertTrue(text.contains("#so this renders as a block."));
        assertFalse(text.contains("/*"), "TOML has no block comment to escape into");
        assertEquals(42, Objects.requireNonNull(storage.read()).value);
    }

    @Test
    void testKeepsLeadingSpacesInComments(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.IndentedCommentConfig> json =
            TestFixtures.storage(tempDir, TestFixtures.IndentedCommentConfig.class);
        ConfigStorage<TestFixtures.IndentedCommentTomlConfig> toml =
            TestFixtures.storage(tempDir, TestFixtures.IndentedCommentTomlConfig.class);

        json.write(new TestFixtures.IndentedCommentConfig());
        toml.write(new TestFixtures.IndentedCommentTomlConfig());
        String jsonText = Files.readString(tempDir.resolve("indented-comments.json5"));
        String tomlText = Files.readString(tempDir.resolve("indented-comments-toml.toml"));

        assertTrue(jsonText.contains("*     indented class line"), jsonText);
        assertTrue(jsonText.contains("*     indented field line"), jsonText);
        assertTrue(tomlText.contains("#    indented class line"), tomlText);
        assertTrue(tomlText.contains("#    indented field line"), tomlText);
    }

    @Test
    void testExcludesFieldsAnnotatedWithConfigIgnore(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.IgnoredFieldConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.IgnoredFieldConfig.class);

        storage.write(new TestFixtures.IgnoredFieldConfig());
        String written = Files.readString(tempDir.resolve("ignored-field.json5"));

        assertTrue(written.contains("persisted"), "non-ignored fields must be written");
        assertFalse(written.contains("ignored"), "@Ignore fields must not appear in the file");
    }

    @Test
    void testDoesNotRestoreIgnoredFieldValueFromFile(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.IgnoredFieldConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.IgnoredFieldConfig.class);

        Files.createDirectories(tempDir);
        Files.writeString(tempDir.resolve("ignored-field.json5"), "{\"persisted\":7,\"ignored\":42}");

        TestFixtures.IgnoredFieldConfig loaded = storage.read();

        assertEquals(7, loaded.persisted);
        assertEquals(99, loaded.ignored, "@Ignore fields keep their constructor default after load");
    }

    @Test
    void testIgnoresPropertyCommentWhenConfigIgnoreIsPresent(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.IgnoredWithPropertyConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.IgnoredWithPropertyConfig.class);

        storage.write(new TestFixtures.IgnoredWithPropertyConfig());
        String written = Files.readString(tempDir.resolve("ignored-with-property.json5"));

        assertFalse(written.contains("ignored"), "@Ignore must exclude the field even when @Property is also present");
        assertFalse(written.contains("This comment must never reach the file."), "@Property comment must not be written for an ignored field");
    }

    @Test
    void testWritesOnlyDeclaredPropertyComments(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.ConstrainedConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.ConstrainedConfig.class);

        storage.write(new TestFixtures.ConstrainedConfig());
        String written = Files.readString(tempDir.resolve("constrained.json5"));

        assertTrue(written.contains("Scale of the HUD."));
        assertFalse(written.contains("Default:"));
        assertFalse(written.contains("Range:"));
        assertFalse(written.contains("Minimum:"));
        assertFalse(written.contains("Maximum length:"));
        assertFalse(written.contains("Must match:"));
        assertFalse(written.contains("Length:"));
        assertFalse(written.contains("Allowed values:"));
    }

    @Test
    void testDoesNotGenerateRestartComments(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.PropertyConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.PropertyConfig.class);

        storage.write(new TestFixtures.PropertyConfig());
        String written = Files.readString(tempDir.resolve("properties.json5"));

        assertFalse(written.contains("Takes effect after a restart."));
    }

    @Test
    void testDoesNotGenerateVersionComments(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.VersionedTomlConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.VersionedTomlConfig.class);

        storage.write(new TestFixtures.VersionedTomlConfig());
        String written = Files.readString(tempDir.resolve("versioned-toml.toml"));

        assertFalse(written.contains("#Revision of this file."));
    }

    @Test
    void testLeavesFilesUnchangedForConfigsThatDeclareNothingExtra(@TempDir Path tempDir) throws IOException {
        ConfigStorage<TestFixtures.SimpleConfig> storage =
            TestFixtures.storage(tempDir, TestFixtures.SimpleConfig.class);

        storage.write(new TestFixtures.SimpleConfig());
        String written = Files.readString(tempDir.resolve("simple.json5"));

        assertFalse(written.contains("Default:"));
        assertFalse(written.contains("configVersion"));
    }
}
