package de.keksuccino.rinku;

import de.keksuccino.rinku.binarydownload.RinkuDownloader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static de.keksuccino.rinku.RinkuInstallerTestSupport.COMMIT_A;
import static de.keksuccino.rinku.RinkuInstallerTestSupport.PLATFORM;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** GTWebUI fork: the launcher leaves {@code jcef-v1/<platform>/<commit>.tar.gz} and its .sha256, the game installs it. */
class RinkuLauncherArchiveTest {

    @TempDir
    Path temporaryDirectory;

    private static final RinkuDownloader.ArtifactDownloader NO_NETWORK = (url, outputFile, maxBytes) -> {
        throw new AssertionError("must not download: " + url);
    };

    private Path archive() {
        return RinkuInstallerTestSupport.installationDirectory(temporaryDirectory, PLATFORM, COMMIT_A).resolveSibling(COMMIT_A + ".tar.gz");
    }

    private Path checksum() {
        return archive().resolveSibling(COMMIT_A + ".tar.gz.sha256");
    }

    private void placeArchive(byte[] bytes, String digest) throws IOException {
        Files.createDirectories(archive().getParent());
        Files.write(archive(), bytes);
        if (digest != null) {
            RinkuInstallerTestSupport.writeChecksum(checksum(), digest);
        }
    }

    private RinkuDownloader offline(RinkuDownloader.ArchiveExtractor extractor) {
        return new RinkuDownloader(RinkuDownloader.OFFICIAL_MIRROR, COMMIT_A, PLATFORM, RinkuDownloader.DownloadPolicy.defaults(), temporaryDirectory, NO_NETWORK, extractor);
    }

    private RinkuDownloader offline(String version) {
        return offline(RinkuInstallerTestSupport.extractor(version));
    }

    @Test
    void launcherArchiveInstallsWithoutTheNetworkAndIsKept() throws Exception {
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("launcher");
        placeArchive(bytes, RinkuInstallerTestSupport.sha256(bytes));
        byte[] sum = Files.readAllBytes(checksum());

        RinkuDownloader.InstallationResult result = offline("launcher").installOrUpdate(true);

        assertFalse(result.downloaded());
        assertEquals("launcher", RinkuInstallerTestSupport.readVersion(result.installationDirectory()));
        assertTrue(Files.isRegularFile(result.installationDirectory().resolve(RinkuJcefInstallationValidator.COMPLETE_MARKER_FILE)));
        assertArrayEquals(bytes, Files.readAllBytes(archive()));
        assertArrayEquals(sum, Files.readAllBytes(checksum()));
    }

    @Test
    void rerunWithTheKeptArchiveReusesTheFolderWithoutUnpacking() throws Exception {
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        placeArchive(bytes, RinkuInstallerTestSupport.sha256(bytes));
        offline("first").installOrUpdate(true);

        RinkuDownloader.InstallationResult result = offline((archive, outputDirectory) -> {
            throw new AssertionError("must not unpack again");
        }).installOrUpdate(true);

        assertFalse(result.downloaded());
        assertEquals("first", RinkuInstallerTestSupport.readVersion(result.installationDirectory()));
        assertArrayEquals(bytes, Files.readAllBytes(archive()));
    }

    @Test
    void missingFolderIsInstalledAgainFromTheKeptArchive() throws Exception {
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        placeArchive(bytes, RinkuInstallerTestSupport.sha256(bytes));
        Path installation = offline("first").installOrUpdate(true).installationDirectory();
        Files.move(installation, installation.resolveSibling("moved-away"));

        RinkuDownloader.InstallationResult result = offline("second").installOrUpdate(true);

        assertEquals("second", RinkuInstallerTestSupport.readVersion(result.installationDirectory()));
        assertTrue(Files.exists(archive()));
        assertTrue(Files.exists(checksum()));
    }

    @Test
    void brokenFolderIsInstalledAgainFromTheKeptArchive() throws Exception {
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        placeArchive(bytes, RinkuInstallerTestSupport.sha256(bytes));
        Path installation = offline("first").installOrUpdate(true).installationDirectory();
        Files.delete(installation.resolve(RinkuJcefInstallationValidator.COMPLETE_MARKER_FILE));

        RinkuDownloader.InstallationResult result = offline("second").installOrUpdate(true);

        assertEquals("second", RinkuInstallerTestSupport.readVersion(result.installationDirectory()));
        assertTrue(Files.isRegularFile(result.installationDirectory().resolve(RinkuJcefInstallationValidator.COMPLETE_MARKER_FILE)));
        assertTrue(Files.exists(archive()));
        assertTrue(Files.exists(checksum()));
    }

    @Test
    void completedInstallationIsReusedAndALeftoverArchiveIsNotOpened() throws Exception {
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        placeArchive(bytes, RinkuInstallerTestSupport.sha256(bytes));
        offline("first").installOrUpdate(true);
        placeArchive(RinkuInstallerTestSupport.archiveBytes("second"), "0".repeat(64));

        RinkuDownloader.InstallationResult result = offline("second").installOrUpdate(true);

        assertEquals("first", RinkuInstallerTestSupport.readVersion(result.installationDirectory()));
        assertTrue(Files.exists(archive()));
    }

    @Test
    void anotherLauncherArchiveReplacesADownloadedInstallationOnce() throws Exception {
        byte[] downloaded = RinkuInstallerTestSupport.archiveBytes("downloaded");
        RinkuInstallerTestSupport.downloader(temporaryDirectory, COMMIT_A, downloaded, RinkuInstallerTestSupport.sha256(downloaded), RinkuInstallerTestSupport.extractor("downloaded")).installOrUpdate(false);
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("launcher");
        placeArchive(bytes, RinkuInstallerTestSupport.sha256(bytes));

        RinkuDownloader.InstallationResult result = offline("launcher").installOrUpdate(false);

        assertFalse(result.downloaded());
        assertEquals("launcher", RinkuInstallerTestSupport.readVersion(result.installationDirectory()));
        try (var left = Files.list(result.installationDirectory().resolveSibling(".staging"))) {
            assertEquals(0, left.count());
        }
        Path again = offline((archive, outputDirectory) -> {
            throw new AssertionError("must not unpack again");
        }).installOrUpdate(false).installationDirectory();
        assertEquals("launcher", RinkuInstallerTestSupport.readVersion(again));
    }

    @Test
    void installedFolderIsUsedWhenAnotherLauncherArchiveCannotBeUnpacked() throws Exception {
        byte[] first = RinkuInstallerTestSupport.archiveBytes("first");
        placeArchive(first, RinkuInstallerTestSupport.sha256(first));
        offline("first").installOrUpdate(true);
        byte[] second = RinkuInstallerTestSupport.archiveBytes("second");
        placeArchive(second, RinkuInstallerTestSupport.sha256(second));

        Path kept = offline((archive, outputDirectory) -> {
            throw new IOException("broken");
        }).installOrUpdate(true).installationDirectory();
        assertEquals("first", RinkuInstallerTestSupport.readVersion(kept));

        assertEquals("second", RinkuInstallerTestSupport.readVersion(offline("second").installOrUpdate(true).installationDirectory()));
    }

    @Test
    void wrongChecksumFailsWithSkipDownloadAndKeepsTheArchive() throws Exception {
        placeArchive(RinkuInstallerTestSupport.archiveBytes("corrupt"), "0".repeat(64));

        assertThrows(IOException.class, () -> offline("corrupt").installOrUpdate(true));

        assertTrue(Files.exists(archive()));
        assertFalse(Files.exists(RinkuInstallerTestSupport.installationDirectory(temporaryDirectory, PLATFORM, COMMIT_A)));
    }

    @Test
    void missingChecksumFailsWithSkipDownload() throws Exception {
        placeArchive(RinkuInstallerTestSupport.archiveBytes("unchecked"), null);

        assertThrows(IOException.class, () -> offline("unchecked").installOrUpdate(true));

        assertFalse(Files.exists(RinkuInstallerTestSupport.installationDirectory(temporaryDirectory, PLATFORM, COMMIT_A)));
    }

    @Test
    void wrongChecksumFallsBackToTheDownloadWhenAllowed() throws Exception {
        placeArchive(RinkuInstallerTestSupport.archiveBytes("corrupt"), "0".repeat(64));
        byte[] downloaded = RinkuInstallerTestSupport.archiveBytes("downloaded");

        RinkuDownloader.InstallationResult result = RinkuInstallerTestSupport.downloader(temporaryDirectory, COMMIT_A, downloaded, RinkuInstallerTestSupport.sha256(downloaded), RinkuInstallerTestSupport.extractor("downloaded")).installOrUpdate(false);

        assertTrue(result.downloaded());
        assertEquals("downloaded", RinkuInstallerTestSupport.readVersion(result.installationDirectory()));
    }

    private void engine(byte[] bytes, String metadata) throws IOException {
        Path jar = temporaryDirectory.resolveSibling("mods/gtwebui-engine-test.jar");
        Files.createDirectories(jar.getParent());
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("gtwebui-engine.sha256"));
            zip.write(metadata.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            var entry = new java.util.zip.ZipEntry("gtwebui-engine.tar.gz");
            entry.setMethod(java.util.zip.ZipEntry.STORED);
            entry.setSize(bytes.length);
            var crc = new java.util.zip.CRC32();
            crc.update(bytes);
            entry.setCrc(crc.getValue());
            zip.putNextEntry(entry);
            zip.write(bytes);
        }
    }

    private String metadata(byte[] bytes) throws Exception {
        return RinkuInstallerTestSupport.sha256(bytes) + " " + COMMIT_A + " " + PLATFORM.getNormalizedName();
    }

    @Test
    void engineWinsOverLauncherAndOnlyReinstallsOnChangeOrMissingMarker() throws Exception {
        temporaryDirectory = temporaryDirectory.resolve("rinku-libraries");
        byte[] launcher = RinkuInstallerTestSupport.archiveBytes("launcher");
        placeArchive(launcher, RinkuInstallerTestSupport.sha256(launcher));
        byte[] first = RinkuInstallerTestSupport.archiveBytes("first");
        engine(first, metadata(first));
        Path leaf = offline("first").installOrUpdate(false).installationDirectory();
        Path marker = archive().resolveSibling(COMMIT_A + ".tar.gz.installed");
        assertEquals(RinkuInstallerTestSupport.sha256(first), Files.readString(marker));
        offline((input, output) -> { throw new AssertionError("unexpected reinstall"); }).installOrUpdate(false);
        Files.delete(marker);
        offline("restored").installOrUpdate(true);
        assertEquals("restored", RinkuInstallerTestSupport.readVersion(leaf));
        byte[] next = RinkuInstallerTestSupport.archiveBytes("second");
        engine(next, metadata(next));
        offline((input, output) -> { throw new IOException("broken"); }).installOrUpdate(false);
        assertEquals("restored", RinkuInstallerTestSupport.readVersion(leaf));
        offline("second").installOrUpdate(false);
        assertEquals("second", RinkuInstallerTestSupport.readVersion(leaf));
        assertArrayEquals(launcher, Files.readAllBytes(archive()));
    }

    @Test
    void invalidEngineNeverFallsBackToDownload() throws Exception {
        temporaryDirectory = temporaryDirectory.resolve("rinku-libraries");
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        for (String invalid : java.util.List.of(metadata(bytes).replace(COMMIT_A, "0".repeat(40)),
                metadata(bytes).replace(RinkuInstallerTestSupport.sha256(bytes), "0".repeat(64)))) {
            engine(bytes, invalid);
            assertThrows(IOException.class, () -> offline("bad").installOrUpdate(false));
        }
    }

    @Test
    void multipleEnginesRequireAValidCache() throws Exception {
        temporaryDirectory = temporaryDirectory.resolve("rinku-libraries");
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        engine(bytes, metadata(bytes));
        Path other = Files.createFile(temporaryDirectory.resolveSibling("mods/gtwebui-engine-extra.jar"));
        assertTrue(RinkuDownloader.waitForEngine(temporaryDirectory, PLATFORM));
        assertTrue(RinkuDownloader.waitForEngine(temporaryDirectory, PLATFORM));
        IOException failure = assertThrows(IOException.class, () -> offline("bad").installOrUpdate(false));
        assertTrue(failure.getMessage().contains("Multiple"));
        Files.delete(other);
        Path leaf = offline("first").installOrUpdate(false).installationDirectory();
        Files.createFile(other);
        assertEquals(leaf, offline("bad").installOrUpdate(false).installationDirectory());
        assertTrue(System.getProperty("gtwebui.engine.error").contains("Multiple"));
    }

    @Test
    void otherPlatformFallsBackToLauncher() throws Exception {
        temporaryDirectory = temporaryDirectory.resolve("rinku-libraries");
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        engine(bytes, metadata(bytes) + "_other");
        assertFalse(RinkuDownloader.waitForEngine(temporaryDirectory, PLATFORM));
        assertFalse(RinkuDownloader.waitForEngine(temporaryDirectory, PLATFORM));
        placeArchive(bytes, RinkuInstallerTestSupport.sha256(bytes));
        assertFalse(offline("launcher").installOrUpdate(true).downloaded());
    }

    @Test
    void wrongCommitKeepsExistingInstallation() throws Exception {
        temporaryDirectory = temporaryDirectory.resolve("rinku-libraries");
        byte[] bytes = RinkuInstallerTestSupport.archiveBytes("first");
        engine(bytes, metadata(bytes));
        Path leaf = offline("first").installOrUpdate(false).installationDirectory();
        engine(bytes, metadata(bytes).replace(COMMIT_A, "0".repeat(40)));
        assertEquals(leaf, offline("bad").installOrUpdate(false).installationDirectory());
        assertTrue(System.getProperty("gtwebui.engine.error").contains("Wrong JCEF commit"));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void cleanupFailureDoesNotHidePreviousInstallation() throws Exception {
        temporaryDirectory = temporaryDirectory.resolve("rinku-libraries");
        byte[] first = RinkuInstallerTestSupport.archiveBytes("first");
        engine(first, metadata(first));
        Path leaf = offline("first").installOrUpdate(false).installationDirectory();
        byte[] next = RinkuInstallerTestSupport.archiveBytes("second");
        engine(next, metadata(next));
        var locked = new java.util.concurrent.atomic.AtomicReference<java.io.FileInputStream>();
        try {
            var result = offline((input, output) -> {
                Path file = Files.createFile(output.toPath().resolve("locked"));
                locked.set(new java.io.FileInputStream(file.toFile()));
                throw new IOException("cannot extract");
            }).installOrUpdate(false);
            assertEquals(leaf, result.installationDirectory());
            assertTrue(System.getProperty("gtwebui.engine.error").contains("cannot extract"));
        } finally {
            if (locked.get() != null) locked.get().close();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void busyInstallationRetainsItsOwnMarker() throws Exception {
        temporaryDirectory = temporaryDirectory.resolve("rinku-libraries");
        byte[] first = RinkuInstallerTestSupport.archiveBytes("first");
        engine(first, metadata(first));
        Path leaf = offline("first").installOrUpdate(false).installationDirectory();
        byte[] next = RinkuInstallerTestSupport.archiveBytes("second");
        engine(next, metadata(next));
        try (var busy = new java.io.FileInputStream(leaf.resolve(RinkuJcefInstallationValidator.COMPLETE_MARKER_FILE).toFile())) {
            offline("second").installOrUpdate(false);
            assertEquals("first", RinkuInstallerTestSupport.readVersion(leaf));
            assertEquals(RinkuInstallerTestSupport.sha256(first), Files.readString(archive().resolveSibling(COMMIT_A + ".tar.gz.installed")));
        }
        engine(first, metadata(first));
        offline((input, output) -> { throw new AssertionError("unnecessary reinstall"); }).installOrUpdate(false);
    }

    @Test
    void lockWaitIsBounded() throws Exception {
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (var held = new RinkuJcefInstaller(temporaryDirectory, PLATFORM, COMMIT_A, ignored -> {})) {
            var attempt = pool.submit(() -> assertThrows(IOException.class, () -> {
                try (var ignored = new RinkuJcefInstaller(temporaryDirectory, PLATFORM, COMMIT_A, e -> {}, 100)) {}
            }));
            try {
                String message = attempt.get(3, java.util.concurrent.TimeUnit.SECONDS).getMessage();
                assertTrue(message.contains("Timed out"));
                assertEquals(message, System.getProperty("gtwebui.engine.error"));
            } finally {
                attempt.cancel(true);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void failedMigrationWriteKeepsLoadedSettingsAndRetriesNextTime() throws Exception {
        Path nested = temporaryDirectory.resolve("rinku/rinku.properties");
        Files.createDirectories(nested.getParent());
        String previous = "cef-disable-web-security=true\ncef-enable-widevine-cdm=true\nbrowser-preload-enabled=true\n"
                + "skip-download=true\nuser-agent=CustomAgent\n";
        Files.writeString(nested, previous);
        RinkuSettings settings = new RinkuSettings(temporaryDirectory.toFile());
        try (var busy = new java.io.FileInputStream(nested.toFile())) {
            settings.load();
            assertTrue(settings.isSkipDownload());
            assertEquals("CustomAgent", settings.getUserAgent());
            assertFalse(settings.isDisableWebSecurity());
            assertFalse(settings.isEnableWidevineCdm());
            assertFalse(settings.isBrowserPreloadEnabled());
            assertEquals(previous, Files.readString(nested));
            try (var entries = Files.list(nested.getParent())) {
                assertEquals(1, entries.count());
            }
        }
        new RinkuSettings(temporaryDirectory.toFile()).load();
        assertTrue(Files.readString(nested).contains("gtwebui-engine-defaults-migrated=true"));
    }

    @Test
    void onlyAutoSavedSettingsMigrateOnce() throws Exception {
        String previous = "cef-disable-web-security=true\ncef-enable-widevine-cdm=true\nbrowser-preload-enabled=true\nskip-download=true\ncustom=preserved\n";
        Path nested = temporaryDirectory.resolve("rinku/rinku.properties");
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, previous);
        RinkuSettings settings = new RinkuSettings(temporaryDirectory.toFile());
        settings.load();
        assertFalse(settings.isDisableWebSecurity());
        assertFalse(settings.isEnableWidevineCdm());
        assertFalse(settings.isBrowserPreloadEnabled());
        assertTrue(settings.isSkipDownload());
        assertTrue(Files.readString(nested).contains("custom=preserved"));
        settings.save();
        Files.writeString(nested, previous, java.nio.file.StandardOpenOption.APPEND);
        settings.load();
        assertTrue(settings.isDisableWebSecurity() && settings.isEnableWidevineCdm() && settings.isBrowserPreloadEnabled());
    }

    @Test
    void launcherSettingsAreNeverMigrated() throws Exception {
        Path launcher = temporaryDirectory.resolve("rinku.properties");
        String previous = "cef-disable-web-security=true\ncef-enable-widevine-cdm=true\nbrowser-preload-enabled=true\n";
        Files.writeString(launcher, previous);
        RinkuSettings settings = new RinkuSettings(temporaryDirectory.toFile());
        settings.load();
        assertTrue(settings.isDisableWebSecurity() && settings.isEnableWidevineCdm() && settings.isBrowserPreloadEnabled());
        assertEquals(previous, Files.readString(launcher));
    }
}
