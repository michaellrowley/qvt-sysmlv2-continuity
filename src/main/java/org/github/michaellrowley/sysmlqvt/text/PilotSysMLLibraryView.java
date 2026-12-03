package org.github.michaellrowley.sysmlqvt.text;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

public final class PilotSysMLLibraryView implements AutoCloseable {
    private final Path path;

    private PilotSysMLLibraryView(Path path) {
        this.path = path;
    }

    public static PilotSysMLLibraryView create(Path library)
        throws IOException {
        Path source = library.toRealPath();
        Path view = Files.createTempDirectory("pilot-sysml-library-");
        try {
            copyDirectory(source, view);
            return new PilotSysMLLibraryView(view);
        } catch (IOException | RuntimeException failure) {
            try {
                deleteDirectory(view);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public Path path() {
        return path;
    }

    @Override
    public void close() throws IOException {
        deleteDirectory(path);
    }

    private static void copyDirectory(Path source, Path destination)
        throws IOException {
        try (Stream<Path> entries = Files.list(source)) {
            for (Path entry : entries.sorted().toList()) {
                String name = entry.getFileName().toString();
                Path copy = destination.resolve(name);
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectory(copy);
                    copyDirectory(entry, copy);
                } else {
                    Files.copy(entry, copy);
                }

                String uriName = encodePathSegment(name);
                if (!uriName.equals(name)) {
                    Path alias = destination.resolve(uriName);
                    if (Files.exists(alias, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException(
                            "Pilot library URI alias collides with an entry: "
                                + alias
                        );
                    }
                    // Pilot's EMF loader can treat URI escapes as literal path names.
                    Files.createSymbolicLink(
                        alias,
                        Path.of(name)
                    );
                }
            }
        }
    }

    private static String encodePathSegment(String name)
        throws IOException {
        try {
            return new URI(null, null, name, null).getRawPath();
        } catch (URISyntaxException exception) {
            throw new IOException(
                "Unable to encode Pilot library path segment: " + name,
                exception
            );
        }
    }

    private static void deleteDirectory(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }
}
