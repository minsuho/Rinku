package de.keksuccino.rinku.binarydownload;

import de.keksuccino.rinku.*;
import de.keksuccino.rinku.util.GameDirectoryUtils;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.ZipFile;
import java.util.zip.ZipEntry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RinkuDownloader {

    private static final Logger LOGGER = LogUtils.getLogger();

    // GTWebUI fork: JCEF releases come from the minsuho/jcef-rinku fork (shared texture paint, M15-14)
    public static final String OFFICIAL_MIRROR = "https://github.com/minsuho/jcef-rinku/releases/download";
    public static final String UPSTREAM_OFFICIAL_MIRROR = "https://github.com/Keksuccino/jcef-rinku/releases/download";
    public static final String FORMER_REPOSITORY_OFFICIAL_MIRROR = "https://github.com/Keksuccino/jcef-mcef/releases/download";
    public static final String PREVIOUS_OFFICIAL_MIRROR = "https://github.com/Keksuccino/mcef_resources/releases/download";
    public static final String LEGACY_OFFICIAL_MIRROR = "https://mcef-download.cinemamod.com";

    private static final String JAVA_CEF_RELEASE_TAG_PREFIX = "java-cef-";
    private static final RinkuDownloadMirror OFFICIAL_DOWNLOAD_MIRROR = RinkuDownloadMirror.parse(OFFICIAL_MIRROR);
    private static final int DOWNLOAD_BUFFER_SIZE_BYTES = 16 * 1024;
    private static final Pattern GNU_SHA256_PATTERN = Pattern.compile("(?i)^([0-9a-f]{64})(?:[ \\t]+\\*?([^\\r\\n]+))?$");
    private static final Pattern BSD_SHA256_PATTERN = Pattern.compile("(?i)^SHA256[ \\t]*\\(([^\\r\\n]+)\\)[ \\t]*=[ \\t]*([0-9a-f]{64})$");
    private static final Pattern SHA256_PATTERN = Pattern.compile("[0-9a-f]{64}");

    private final String host;
    private final RinkuDownloadMirror configuredMirror;
    private final String javaCefCommitHash;
    private final OSPlatform platform;
    private final DownloadPolicy downloadPolicy;
    private final Path librariesDirectoryOverride;
    private final ArtifactDownloader artifactDownloader;
    private final ArchiveExtractor archiveExtractor;

    /** Installer network and decompression limits. */
    public record DownloadPolicy(MirrorPolicy mirrorPolicy, boolean enforceChecksums, int connectTimeoutMs, int readTimeoutMs, long maxArchiveBytes, long maxChecksumBytes, long maxExtractedBytes) {
        public DownloadPolicy {
            mirrorPolicy = mirrorPolicy == null ? MirrorPolicy.OFFICIAL_ONLY : mirrorPolicy;
            connectTimeoutMs = Math.max(1_000, connectTimeoutMs);
            readTimeoutMs = Math.max(1_000, readTimeoutMs);
            maxArchiveBytes = Math.max(1_048_576L, maxArchiveBytes);
            maxChecksumBytes = Math.max(512L, maxChecksumBytes);
            maxExtractedBytes = Math.max(1_048_576L, maxExtractedBytes);
        }

        public static DownloadPolicy defaults() {
            return new DownloadPolicy(MirrorPolicy.OFFICIAL_ONLY, true, 15_000, 60_000, 750L * 1024L * 1024L, 64L * 1024L, 2_000L * 1024L * 1024L);
        }
    }

    public record InstallationResult(Path installationDirectory, boolean downloaded) {
        public InstallationResult {
            installationDirectory = Objects.requireNonNull(installationDirectory, "JCEF installation directory must not be null").toAbsolutePath().normalize();
        }
    }

    public RinkuDownloader(String host, OSPlatform platform) {
        this(host, JcefRuntimeIdentity.JAVA_CEF_COMMIT, platform, DownloadPolicy.defaults(), null, null, null);
    }

    public RinkuDownloader(String host, OSPlatform platform, DownloadPolicy downloadPolicy) {
        this(host, JcefRuntimeIdentity.JAVA_CEF_COMMIT, platform, downloadPolicy, null, null, null);
    }

    /**
     * Injectable constructor used by deterministic installer integrations and regression tests.
     * Production callers should normally use the shorter constructors so the build-pinned commit and real I/O remain authoritative.
     */
    public RinkuDownloader(String host, String javaCefCommitHash, OSPlatform platform, DownloadPolicy downloadPolicy, Path librariesDirectory, ArtifactDownloader artifactDownloader, ArchiveExtractor archiveExtractor) {
        this.javaCefCommitHash = RinkuJcefInstallationValidator.normalizeCommit(javaCefCommitHash);
        this.platform = Objects.requireNonNull(platform, "Rinku platform must not be null");
        this.downloadPolicy = downloadPolicy == null ? DownloadPolicy.defaults() : downloadPolicy;
        configuredMirror = resolveConfiguredMirror(host, this.downloadPolicy.mirrorPolicy());
        this.host = configuredMirror == null ? OFFICIAL_MIRROR : configuredMirror.externalForm();
        librariesDirectoryOverride = librariesDirectory == null ? null : librariesDirectory.toAbsolutePath().normalize();
        this.artifactDownloader = artifactDownloader;
        this.archiveExtractor = archiveExtractor;
    }

    public String getHost() {
        return host;
    }

    public String getJavaCefDownloadUrl() {
        return archiveUri(resolveMirrorCandidates().getFirst()).toASCIIString();
    }

    public String getJavaCefChecksumDownloadUrl() {
        return checksumUri(resolveMirrorCandidates().getFirst()).toASCIIString();
    }

    public DownloadPolicy getDownloadPolicy() {
        return downloadPolicy;
    }

    /** Reuses only a valid completed exact-commit leaf; otherwise installs it under one platform lock. */
    public InstallationResult installOrUpdate(boolean skipDownload) throws IOException {
        try (RinkuJcefInstaller installer = newInstaller()) {
            installer.recover();
            Path reusable = installer.findReusableInstallation();
            Path engine = null;
            try {
                engine = engineJar(getLibrariesDirectory());
                if (engine != null) {
                    Path installed = installEngine(installer, engine, reusable);
                    if (installed != null) return new InstallationResult(installed, false);
                }
            } catch (IOException | RuntimeException failure) {
                try {
                    installer.discardPrepared();
                } catch (Throwable cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                String reason = (engine == null ? "mods" : engine.getFileName()) + ": " + failure.getMessage();
                System.setProperty("gtwebui.engine.error", reason);
                LOGGER.error("GTWebUI engine installation failed: {}", reason, failure);
                if (reusable != null && installer.findReusableInstallation() != null) {
                    LOGGER.warn("Keeping the previous JCEF installation");
                    return new InstallationResult(reusable, false);
                }
                throw new IOException(reason, failure);
            }
            // GTWebUI fork: the launcher leaves the archive, the game installs it and keeps it for the launcher's file check (docs/launcher-contract.md §3)
            Path launcherArchive = installer.launcherArchive();
            boolean launcherArchivePlaced = Files.exists(launcherArchive, LinkOption.NOFOLLOW_LINKS);
            if (reusable != null && (!launcherArchivePlaced || !isAnotherLauncherArchive(installer, launcherArchive))) {
                return new InstallationResult(reusable, false);
            }
            if (launcherArchivePlaced) {
                installer.prepareFresh();
                try {
                    Path installed = installFromLauncherArchive(installer, launcherArchive, reusable != null);
                    return new InstallationResult(installed, false);
                } catch (IOException | RuntimeException failure) {
                    try {
                        installer.discardPrepared();
                    } catch (Throwable cleanupFailure) {
                        failure.addSuppressed(cleanupFailure);
                    }
                    Path kept = reusable == null ? null : installer.findReusableInstallation();
                    if (kept != null) {
                        LOGGER.warn("The launcher-placed JCEF archive {} could not replace the installed JCEF; using the installed one", launcherArchive.getFileName(), failure);
                        return new InstallationResult(kept, false);
                    }
                    if (skipDownload) {
                        throw new IOException("skip-download=true and the launcher-placed JCEF archive " + launcherArchive.getFileName() + " could not be installed", failure);
                    }
                    LOGGER.warn("The launcher-placed JCEF archive {} could not be installed; downloading instead", launcherArchive.getFileName(), failure);
                }
            }
            if (skipDownload) {
                throw new IOException("skip-download=true but the exact JCEF commit has no complete valid local installation");
            }

            Throwable lastFailure = null;
            List<RinkuDownloadMirror> mirrors = resolveMirrorCandidates();
            for (int index = 0; index < mirrors.size(); index++) {
                RinkuDownloadMirror mirror = mirrors.get(index);
                installer.prepareFresh();
                try {
                    Path installed = installFromMirror(installer, mirror);
                    return new InstallationResult(installed, true);
                } catch (IOException | RuntimeException failure) {
                    lastFailure = failure;
                    try {
                        installer.discardPrepared();
                    } catch (Throwable cleanupFailure) {
                        failure.addSuppressed(cleanupFailure);
                    }
                    LOGGER.warn("JCEF release validation failed for {}; trying the next permitted mirror if available", mirror.safeLogIdentity());
                }
            }
            throw asIOExceptionOrThrowRuntime(lastFailure);
        }
    }

    /** Removes abandoned same-filesystem staging directories without touching any commit leaf. */
    public void recoverInterruptedInstallation() throws IOException {
        try (RinkuJcefInstaller installer = newInstaller()) {
            installer.recover();
        }
    }

    private Path installFromMirror(RinkuJcefInstaller installer, RinkuDownloadMirror mirror) throws IOException {
        String expectedChecksum = downloadChecksumFromMirror(installer, mirror);
        RinkuDownloadListener.INSTANCE.setTask(Component.translatable("rinku.downloader.task.downloading_framework"));
        downloadArtifact(mirror, archiveAssetName(), installer.candidateArchive().toFile(), downloadPolicy.maxArchiveBytes());
        try (RinkuVerifiedArchiveSource archive = RinkuVerifiedArchiveSource.open(installer.candidateArchive(), downloadPolicy.maxArchiveBytes())) {
            String actualDigest = archive.calculateDigest();
            if (expectedChecksum != null && !expectedChecksum.equals(actualDigest)) {
                throw new IOException("Checksum mismatch for downloaded JCEF archive");
            }
            extractArchive(archive, actualDigest, installer.extractionDirectory().toFile());
        }
        return installer.publish();
    }

    /** GTWebUI fork: the same checks as a download (the .sha256 is always required), from the launcher's file in place. */
    private Path installFromLauncherArchive(RinkuJcefInstaller installer, Path archivePath, boolean replaceReusable) throws IOException {
        LOGGER.info("Installing JCEF from the launcher-placed archive {}", archivePath.getFileName());
        String expectedChecksum = readChecksum(archivePath.resolveSibling(archivePath.getFileName() + ".sha256").toFile(), true);
        if (expectedChecksum == null) {
            throw new IOException("The launcher-placed JCEF archive has no .sha256 beside it");
        }
        return installLocal(installer, archivePath, expectedChecksum, replaceReusable);
    }

    // Read the file directly: the mod may live in a different module layer on Forge / NeoForge.
    public static Path engineJar(Path libraries) throws IOException {
        Path mods = libraries.resolveSibling("mods");
        if (Files.notExists(mods)) return null;
        Path found = null;
        try (var jars = Files.newDirectoryStream(mods, "gtwebui-engine-*.jar")) {
            for (Path jar : jars) {
                if (found != null) throw new IOException("Multiple GTWebUI engine jars in mods");
                found = jar;
            }
        }
        return found;
    }

    private static String[] engineMetadata(ZipFile zip) throws IOException {
        ZipEntry metadata = zip.getEntry("gtwebui-engine.sha256");
        if (metadata == null || metadata.getSize() > 256) throw new IOException("Missing or oversized engine SHA-256");
        try (InputStream input = zip.getInputStream(metadata)) {
            String[] values = new String(input.readNBytes(257), StandardCharsets.US_ASCII).trim().split(" ");
            if (values.length != 3 || !SHA256_PATTERN.matcher(values[0]).matches()) throw new IOException("Invalid engine metadata");
            return values;
        }
    }

    // Decide only whether to wait. The locked installer handles errors and may still recover an existing engine.
    public static boolean waitForEngine(Path libraries, OSPlatform platform) {
        try {
            Path engine = engineJar(libraries);
            if (engine == null) return false;
            try (ZipFile zip = new ZipFile(engine.toFile())) {
                return platform.getNormalizedName().equals(engineMetadata(zip)[2]);
            }
        } catch (IOException | RuntimeException failure) {
            return true;
        }
    }

    private Path installEngine(RinkuJcefInstaller installer, Path engine, Path reusable) throws IOException {
        String digest;
        try (ZipFile zip = new ZipFile(engine.toFile())) {
            String[] values = engineMetadata(zip);
            if (!platform.getNormalizedName().equals(values[2])) {
                LOGGER.info("Ignoring {} for platform {} on {}", engine.getFileName(), values[2], platform.getNormalizedName());
                return null;
            }
            System.setProperty("gtwebui.engine.jar", engine.getFileName().toString());
            if (!javaCefCommitHash.equals(values[1])) throw new IOException("Wrong JCEF commit: " + values[1]);
            digest = values[0];
            ZipEntry archive = zip.getEntry("gtwebui-engine.tar.gz");
            if (archive == null || archive.getMethod() != ZipEntry.STORED
                    || archive.getSize() <= 0 || archive.getSize() > downloadPolicy.maxArchiveBytes()) {
                throw new IOException("Missing, oversized or malformed engine archive");
            }
            Path marker = installer.launcherArchiveMarker();
            if (reusable != null && Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                    && Files.size(marker) == 64 && digest.equals(Files.readString(marker))) return reusable;
            LOGGER.info("Installing JCEF from {}", engine.getFileName());
            installer.prepareFresh();
            try (InputStream input = zip.getInputStream(archive);
                 var out = new BufferedOutputStream(Files.newOutputStream(installer.candidateArchive(), StandardOpenOption.CREATE_NEW))) {
                byte[] buffer = new byte[65536];
                long remaining = archive.getSize();
                for (int n; (n = input.read(buffer)) != -1;) {
                    remaining -= n;
                    if (remaining < 0) throw new IOException("Engine archive exceeds declared size");
                    out.write(buffer, 0, n);
                }
                if (remaining != 0) throw new IOException("Incomplete engine archive");
            }
        }
        return installLocal(installer, installer.candidateArchive(), digest, reusable != null);
    }

    private Path installLocal(RinkuJcefInstaller installer, Path archivePath, String expectedChecksum, boolean replaceReusable) throws IOException {
        try (RinkuVerifiedArchiveSource archive = RinkuVerifiedArchiveSource.open(archivePath, downloadPolicy.maxArchiveBytes())) {
            String actualDigest = archive.calculateDigest();
            if (!expectedChecksum.equals(actualDigest)) {
                throw new IOException("Checksum mismatch for the local JCEF archive");
            }
            extractArchive(archive, actualDigest, installer.extractionDirectory().toFile());
        }
        Path installed = installer.publish(replaceReusable);
        try {
            Files.writeString(installer.launcherArchiveMarker(), expectedChecksum, StandardOpenOption.CREATE_NEW);
        } catch (IOException failure) {
            LOGGER.warn("Could not record the installed launcher-placed JCEF archive; it is installed again next time", failure);
        }
        return installed;
    }

    /** Same commit, other build (for example with more codecs): only the small .sha256 is read, not the archive. */
    private boolean isAnotherLauncherArchive(RinkuJcefInstaller installer, Path archivePath) {
        try {
            String placed = readChecksum(archivePath.resolveSibling(archivePath.getFileName() + ".sha256").toFile(), true);
            Path marker = installer.launcherArchiveMarker();
            return placed != null && !(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) && placed.equals(Files.readString(marker).trim()));
        } catch (IOException failure) {
            return false;
        }
    }

    private String downloadChecksumFromMirror(RinkuJcefInstaller installer, RinkuDownloadMirror mirror) throws IOException {
        try {
            RinkuDownloadListener.INSTANCE.setTask(Component.translatable("rinku.downloader.task.downloading_checksum"));
            downloadArtifact(mirror, checksumAssetName(), installer.candidateChecksum().toFile(), downloadPolicy.maxChecksumBytes());
            String expectedChecksum = readChecksum(installer.candidateChecksum().toFile(), downloadPolicy.enforceChecksums());
            if (expectedChecksum == null && downloadPolicy.enforceChecksums()) {
                throw new IOException("Missing or invalid JCEF checksum");
            }
            if (expectedChecksum == null) {
                installer.discardCandidateChecksum();
            }
            return expectedChecksum;
        } catch (IOException failure) {
            if (downloadPolicy.enforceChecksums()) {
                throw failure;
            }
            LOGGER.warn("A valid JCEF checksum was unavailable from {}; continuing with the explicitly unchecked archive from that mirror", mirror.safeLogIdentity());
            installer.discardCandidateChecksum();
            return null;
        }
    }

    private RinkuJcefInstaller newInstaller() throws IOException {
        return new RinkuJcefInstaller(getLibrariesDirectory(), platform, javaCefCommitHash, failure -> LOGGER.warn("Could not completely clean JCEF installer staging residue; cleanup will retry later.", failure));
    }

    private Path getLibrariesDirectory() {
        return librariesDirectoryOverride == null ? GameDirectoryUtils.getGameDirectory().toPath().resolve("rinku-libraries") : librariesDirectoryOverride;
    }

    private void downloadArtifact(RinkuDownloadMirror mirror, String assetName, File outputFile, long maxBytes) throws IOException {
        Path output = outputFile.toPath();
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Refusing to replace pre-existing JCEF download target: " + output);
        }
        try {
            URI assetUri = mirror.assetUri(javaCefReleaseTag(), assetName);
            if (artifactDownloader != null) {
                artifactDownloader.download(assetUri.toASCIIString(), outputFile, maxBytes);
            } else {
                downloadFile(assetUri, mirror.safeLogIdentity(), outputFile, maxBytes);
            }
            if (!Files.isRegularFile(output, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("JCEF download did not create a safe regular file: " + output);
            }
            long size = Files.size(output);
            if (size <= 0L || size > maxBytes) {
                throw new IOException("Downloaded JCEF artifact size is outside the configured limit");
            }
        } catch (IOException | RuntimeException failure) {
            try {
                if (Files.isRegularFile(output, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(output)) {
                    Files.deleteIfExists(output);
                }
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private void extractArchive(RinkuVerifiedArchiveSource archive, String expectedDigest, File outputDirectory) throws IOException {
        RinkuDownloadListener.INSTANCE.setTask(Component.translatable("rinku.downloader.task.extracting"));
        if (archiveExtractor != null) {
            archive.verifiedPass(expectedDigest, input -> archiveExtractor.extract(input, outputDirectory));
            return;
        }
        RinkuSecureArchiveExtractor.extract(archive, expectedDigest, outputDirectory, platform, downloadPolicy, RinkuDownloadListener.INSTANCE::setProgress);
    }

    private void downloadFile(URI assetUri, String mirrorIdentity, File outputFile, long maxBytes) throws IOException {
        Path output = outputFile.toPath().toAbsolutePath().normalize();
        Path parent = output.getParent();
        if (parent == null || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unsafe JCEF download directory: " + parent);
        }
        Path tempOutput = parent.resolve("." + output.getFileName() + ".part-" + java.util.UUID.randomUUID());
        long readBytes = 0L;
        HttpURLConnection urlConnection = null;

        try {
            LOGGER.info("Downloading JCEF asset {} from {}", output.getFileName(), mirrorIdentity);
            URL url = assetUri.toURL();
            urlConnection = (HttpURLConnection) url.openConnection();
            urlConnection.setConnectTimeout(downloadPolicy.connectTimeoutMs());
            urlConnection.setReadTimeout(downloadPolicy.readTimeoutMs());
            urlConnection.setInstanceFollowRedirects(true);
            urlConnection.connect();

            int responseCode = urlConnection.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                throw new IOException("Unexpected HTTP status " + responseCode);
            }
            if (!"https".equalsIgnoreCase(urlConnection.getURL().getProtocol())) {
                throw new IOException("JCEF download redirected outside HTTPS");
            }
            long fileSize = urlConnection.getContentLengthLong();
            if (fileSize > maxBytes) {
                throw new IOException("Remote file size exceeds configured limit");
            }

            try (BufferedInputStream inputStream = new BufferedInputStream(urlConnection.getInputStream(), DOWNLOAD_BUFFER_SIZE_BYTES); FileChannel outputChannel = FileChannel.open(tempOutput, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                BufferedOutputStream outputStream = new BufferedOutputStream(Channels.newOutputStream(outputChannel), DOWNLOAD_BUFFER_SIZE_BYTES);
                byte[] buffer = new byte[DOWNLOAD_BUFFER_SIZE_BYTES];
                int count;
                while ((count = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, count);
                    readBytes += count;
                    if (readBytes > maxBytes) {
                        throw new IOException("Downloaded file size exceeded configured limit");
                    }
                    long progressTotal = fileSize > 0L ? fileSize : maxBytes;
                    RinkuDownloadListener.INSTANCE.setProgress(Math.min(0.99f, (float) readBytes / progressTotal));
                }
                outputStream.flush();
                outputChannel.force(true);
            }
            try {
                Files.move(tempOutput, output, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(tempOutput, output);
            }
            RinkuDownloadListener.INSTANCE.setProgress(1.0f);
        } catch (IOException failure) {
            IOException sanitizedFailure = new IOException("Failed to download a JCEF asset from " + mirrorIdentity + " (" + failure.getClass().getSimpleName() + ")");
            try {
                Files.deleteIfExists(tempOutput);
            } catch (IOException cleanupFailure) {
                sanitizedFailure.addSuppressed(new IOException("Temporary JCEF download cleanup failed"));
            }
            throw sanitizedFailure;
        } finally {
            if (urlConnection != null) {
                urlConnection.disconnect();
            }
        }
    }

    private String readChecksum(File checksumFile, boolean strict) throws IOException {
        Path path = checksumFile.toPath();
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        String content;
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            long checksumSize = channel.size();
            if (checksumSize <= 0L || checksumSize > downloadPolicy.maxChecksumBytes()) {
                if (strict) {
                    throw new IOException("Checksum file size out of bounds: " + checksumFile.getName());
                }
                return null;
            }
            ByteBuffer buffer = ByteBuffer.allocate(Math.toIntExact(checksumSize));
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) < 0) {
                    throw new IOException("Checksum file changed while it was being read: " + checksumFile.getName());
                }
            }
            if (channel.size() != checksumSize) {
                throw new IOException("Checksum file changed while it was being read: " + checksumFile.getName());
            }
            content = StandardCharsets.UTF_8.decode(buffer.flip()).toString();
        }
        String checksum = extractSha256Token(content);
        if (checksum == null && strict) {
            throw new IOException("Checksum file does not contain a valid SHA-256 digest: " + checksumFile.getName());
        }
        return checksum;
    }

    private String extractSha256Token(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String trimmed = content.strip();
        Matcher gnuMatcher = GNU_SHA256_PATTERN.matcher(trimmed);
        if (gnuMatcher.matches()) {
            String assetName = gnuMatcher.group(2);
            return assetName == null || checksumAssetMatches(assetName) ? normalizeDigest(gnuMatcher.group(1)) : null;
        }
        Matcher bsdMatcher = BSD_SHA256_PATTERN.matcher(trimmed);
        if (bsdMatcher.matches() && checksumAssetMatches(bsdMatcher.group(1))) {
            return normalizeDigest(bsdMatcher.group(2));
        }
        return null;
    }

    private boolean checksumAssetMatches(String assetName) {
        String normalizedName = assetName.strip().replace('\\', '/');
        int finalSeparator = normalizedName.lastIndexOf('/');
        String baseName = finalSeparator < 0 ? normalizedName : normalizedName.substring(finalSeparator + 1);
        return baseName.equalsIgnoreCase(archiveAssetName());
    }

    private String javaCefReleaseTag() {
        return JAVA_CEF_RELEASE_TAG_PREFIX + javaCefCommitHash;
    }

    private String archiveAssetName() {
        return platform.getNormalizedName() + ".tar.gz";
    }

    private String checksumAssetName() {
        return archiveAssetName() + ".sha256";
    }

    private URI archiveUri(RinkuDownloadMirror mirror) {
        return mirror.assetUri(javaCefReleaseTag(), archiveAssetName());
    }

    private URI checksumUri(RinkuDownloadMirror mirror) {
        return mirror.assetUri(javaCefReleaseTag(), checksumAssetName());
    }

    private List<RinkuDownloadMirror> resolveMirrorCandidates() {
        List<RinkuDownloadMirror> mirrors = new ArrayList<>();
        switch (downloadPolicy.mirrorPolicy()) {
            case OFFICIAL_ONLY -> mirrors.add(OFFICIAL_DOWNLOAD_MIRROR);
            case PREFER_CONFIGURED -> {
                if (configuredMirror != null) {
                    mirrors.add(configuredMirror);
                }
                if (configuredMirror == null || !configuredMirror.externalForm().equals(OFFICIAL_DOWNLOAD_MIRROR.externalForm())) {
                    mirrors.add(OFFICIAL_DOWNLOAD_MIRROR);
                }
            }
            case CONFIGURED_ONLY -> {
                if (configuredMirror == null) {
                    throw new IllegalStateException("Configured mirror is invalid for CONFIGURED_ONLY policy");
                }
                mirrors.add(configuredMirror);
            }
        }
        return List.copyOf(mirrors);
    }

    private static RinkuDownloadMirror resolveConfiguredMirror(String host, MirrorPolicy policy) {
        if (policy == MirrorPolicy.OFFICIAL_ONLY) {
            return null;
        }
        if (host == null || host.isBlank()) {
            if (policy == MirrorPolicy.CONFIGURED_ONLY) {
                throw new IllegalArgumentException("CONFIGURED_ONLY requires a valid JCEF mirror");
            }
            return null;
        }
        String trimmed = host.trim();
        String normalized = normalizeOfficialMirror(trimmed);
        if (!normalized.equals(trimmed)) {
            LOGGER.warn("Migrating the former default JCEF download mirror to the current official mirror");
        }
        try {
            return RinkuDownloadMirror.parse(normalized);
        } catch (IllegalArgumentException failure) {
            if (policy == MirrorPolicy.CONFIGURED_ONLY) {
                throw new IllegalArgumentException("CONFIGURED_ONLY requires a valid JCEF mirror");
            }
            LOGGER.warn("Ignoring an invalid configured JCEF mirror and using the official mirror");
            return null;
        }
    }

    public static String normalizeOfficialMirror(String mirror) {
        if (mirror == null) {
            return null;
        }
        String normalized = stripTrailingSlash(mirror.trim());
        if (stripTrailingSlash(UPSTREAM_OFFICIAL_MIRROR).equalsIgnoreCase(normalized) || stripTrailingSlash(FORMER_REPOSITORY_OFFICIAL_MIRROR).equalsIgnoreCase(normalized) || stripTrailingSlash(PREVIOUS_OFFICIAL_MIRROR).equalsIgnoreCase(normalized) || stripTrailingSlash(LEGACY_OFFICIAL_MIRROR).equalsIgnoreCase(normalized)) {
            return OFFICIAL_MIRROR;
        }
        return normalized;
    }

    private static String normalizeDigest(String digest) {
        String normalized = digest.toLowerCase(Locale.ROOT);
        if (!SHA256_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Invalid SHA-256 digest");
        }
        return normalized;
    }

    private static String stripTrailingSlash(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return end == value.length() ? value : value.substring(0, end);
    }

    private static IOException asIOExceptionOrThrowRuntime(Throwable failure) throws IOException {
        if (failure instanceof IOException ioFailure) {
            return ioFailure;
        }
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        return new IOException("Failed to obtain and validate a JCEF release from the permitted mirror set", failure);
    }

    public enum MirrorPolicy {
        OFFICIAL_ONLY,
        PREFER_CONFIGURED,
        CONFIGURED_ONLY
    }

    @FunctionalInterface
    public interface ArtifactDownloader {
        void download(String assetUrl, File outputFile, long maxBytes) throws IOException;
    }

    @FunctionalInterface
    public interface ArchiveExtractor {
        void extract(InputStream archive, File outputDirectory) throws IOException;
    }

}
