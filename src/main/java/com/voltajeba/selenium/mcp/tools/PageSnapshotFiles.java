package com.voltajeba.selenium.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Where the whole-page tools ({@code getPageSource}, {@code getPageScripts},
 * {@code getPageStyles}) put their results: a file under {@code --selenium.mcp.output-dir} (default
 * {@code .selenium-mcp} in the working directory, with a {@code .gitignore} that ignores everything in it),
 * and only its path and size in the tool result. A whole page can be hundreds of kilobytes, and a tool
 * result stays in the chat and is re-sent on every later turn; agents with file tools search the file
 * for the part they need instead.
 * <p>
 * Files are written to be searched line by line: JSON is pretty-printed and HTML gets a line break
 * between adjacent tags. {@code --selenium.mcp.page-output=inline} returns the results in the tool result
 * as before, for clients that cannot read files on this machine.
 * <p>
 * {@code getPageElements} is usually small, since the agent has already narrowed it with a locator;
 * it goes to a file only above {@code --selenium.mcp.inline-limit} characters ({@link #deliverIfLarge}).
 * <p>
 * {@code getWaitCodeSnippets}' helper class goes there too ({@link #saveCode}), as {@code Waits.java}: it is
 * the largest result a session gets and is copied rather than read, so the agent copies the file instead.
 */
@Component
public class PageSnapshotFiles {

    private static final Logger log = LoggerFactory.getLogger(PageSnapshotFiles.class);

    static final String DEFAULT_DIR = ".selenium-mcp";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** What a snapshot holds, which decides its file name, extension and formatting. */
    enum Kind {
        PAGE_SOURCE("page-source", "html", "Page source"),
        PAGE_ELEMENTS("page-elements", "json", "Page elements"),
        PAGE_SCRIPTS("page-scripts", "json", "Page scripts"),
        PAGE_STYLES("page-styles", "json", "Page styles"),
        MATCHING_ELEMENTS("matching-elements", "json", "Matching elements"),
        PAGE_OUTLINE("page-outline", "txt", "Page outline"),
        /** Java source, which must be named after its public class: one fixed file that each save overwrites. */
        WAITS_HELPER("Waits", "java", "Waits helper class", true);

        final String prefix;
        final String extension;
        final String label;
        final boolean fixedName;

        Kind(String prefix, String extension, String label) {
            this(prefix, extension, label, false);
        }

        Kind(String prefix, String extension, String label, boolean fixedName) {
            this.prefix = prefix;
            this.extension = extension;
            this.label = label;
            this.fixedName = fixedName;
        }
    }

    /** Characters a usually-small result may have before it goes to a file: about 5,000 tokens. */
    static final int DEFAULT_INLINE_LIMIT = 20_000;
    private static final String SEARCH_HINT = " Search it with your file tools (e.g. grep for an id, data-testid, "
            + "aria-label, name or visible text) rather than reading it whole.";

    private final boolean inline;
    private final int inlineLimit;
    private final Path configuredDir;
    private final boolean dirConfigured;
    private Path dir;

    public PageSnapshotFiles(String pageOutput, String outputDir) {
        this(pageOutput, outputDir, DEFAULT_INLINE_LIMIT);
    }

    @Autowired
    public PageSnapshotFiles(@Value("${selenium.mcp.page-output:file}") String pageOutput,
                             @Value("${selenium.mcp.output-dir:}") String outputDir,
                             @Value("${selenium.mcp.inline-limit:" + DEFAULT_INLINE_LIMIT + "}") int inlineLimit) {
        String mode = pageOutput.strip().toLowerCase(Locale.ROOT);
        if (!mode.equals("file") && !mode.equals("inline")) {
            throw new IllegalArgumentException("selenium.mcp.page-output must be file or inline, got " + pageOutput);
        }
        if (inlineLimit < 1) {
            throw new IllegalArgumentException("selenium.mcp.inline-limit must be 1 or more, got " + inlineLimit);
        }
        this.inline = mode.equals("inline");
        this.inlineLimit = inlineLimit;
        this.dirConfigured = !outputDir.isBlank();
        this.configuredDir = Path.of(dirConfigured ? outputDir.strip() : DEFAULT_DIR).toAbsolutePath().normalize();
    }

    /** Whether results go in the tool result rather than a file. */
    public boolean inline() {
        return inline;
    }

    /**
     * Writes {@code content} to a new file and describes it for the agent.
     *
     * @param page the page's title and URL, for the agent to tell snapshots apart; may be null
     * @throws IOException if no output directory can be written to
     */
    public String save(Kind kind, String content, String page) throws IOException {
        return kind.label + " saved to " + write(kind, content, page) + SEARCH_HINT
                + " It is a snapshot of the page now: after the page changes, query the live page again, e.g. with "
                + "getPageElements with a locator, which returns small results directly.";
    }

    /**
     * Returns {@code content} as the tool result in inline mode; otherwise saves it and returns where.
     * A failure to write says how to fix it, in the style of every other tool failure.
     */
    String deliver(Kind kind, String content, Tools tools, String label) {
        if (inline) {
            return content;
        }
        try {
            return save(kind, content, page(tools));
        } catch (IOException | RuntimeException e) {
            return label + "Failed to save " + kind.label.toLowerCase(Locale.ROOT) + " to a file: "
                    + ErrorMessages.of(e) + ". Set --selenium.mcp.output-dir to a writable folder, or "
                    + "--selenium.mcp.page-output=inline to get results in the tool result.";
        }
    }

    /**
     * For a result that is usually small: returned as is up to {@code --selenium.mcp.inline-limit} characters,
     * saved to a file above it, with the JSON's top-level counts (e.g. totalMatches) in the message so the
     * agent can tell what it got without opening the file. If the file can't be written, the result is
     * returned as is: too long beats no answer.
     *
     * @param narrow how to ask for a smaller result, for the agent that would rather have it directly
     */
    String deliverIfLarge(Kind kind, String content, Tools tools, String narrow) {
        if (inline || content == null || content.length() <= inlineLimit) {
            return content;
        }
        try {
            return kind.label + ": " + String.format(Locale.ROOT, "%,d", content.length()) + " characters, over the "
                    + String.format(Locale.ROOT, "%,d", inlineLimit) + " returned directly"
                    + topLevelFacts(content) + ". Saved to " + write(kind, content, page(tools)) + SEARCH_HINT
                    + " " + narrow;
        } catch (IOException | RuntimeException e) {
            log.warn("Could not save {} to a file; returning it directly", kind.prefix, e);
            return content;
        }
    }

    /**
     * Writes generated source code (not a page snapshot) to its file and describes it, e.g.
     * {@code Waits helper class saved to /p/.selenium-mcp/Waits.java (9,876 characters, 210 lines).}
     *
     * @throws IOException if no output directory can be written to
     */
    String saveCode(Kind kind, String content) throws IOException {
        return kind.label + " saved to " + write(kind, content, null);
    }

    /** The file's path, size and page, e.g. {@code /p/.selenium-mcp/x.json (1,234 characters, 56 lines) for ...}. */
    private String write(Kind kind, String content, String page) throws IOException {
        String formatted = format(kind, content);
        Path file = newFile(kind);
        Files.writeString(file, formatted, StandardCharsets.UTF_8);
        long lines = formatted.lines().count();
        return file + " (" + String.format(Locale.ROOT, "%,d", formatted.length()) + " characters, "
                + String.format(Locale.ROOT, "%,d", lines) + " lines)"
                + (page == null || page.isBlank() ? "" : " for " + page) + ".";
    }

    /** {@code " (totalMatches: 80, returnedMatches: 50, truncated: true)"}, from a JSON object's scalar fields. */
    static String topLevelFacts(String json) {
        try {
            JsonNode root = JSON.readTree(json);
            if (root == null || !root.isObject()) {
                return "";
            }
            StringBuilder facts = new StringBuilder();
            root.properties().forEach(field -> {
                if (field.getValue().isNumber() || field.getValue().isBoolean()) {
                    facts.append(facts.isEmpty() ? "" : ", ").append(field.getKey()).append(": ")
                            .append(field.getValue().asText());
                }
            });
            return facts.isEmpty() ? "" : " (" + facts + ")";
        } catch (IOException e) {
            return "";
        }
    }

    private static String page(Tools tools) {
        try {
            String title = tools.getTitle();
            String url = tools.getCurrentUrl();
            return (title == null || title.isBlank() ? "" : "\"" + title + "\" ") + "(" + url + ")";
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String format(Kind kind, String content) {
        if (content == null) {
            return "";
        }
        if (kind.extension.equals("json")) {
            try {
                JsonNode node = JSON.readTree(content);
                return JSON.writeValueAsString(node) + System.lineSeparator();
            } catch (IOException e) {
                return content;
            }
        }
        if (!kind.extension.equals("html")) {
            return content;
        }
        // One tag per line, so a grep hit is one element rather than the whole minified page.
        return content.replaceAll(">\\s*<", ">\n<");
    }

    private synchronized Path newFile(Kind kind) throws IOException {
        Path directory = directory();
        if (kind.fixedName) {
            return directory.resolve(kind.prefix + "." + kind.extension);
        }
        String base = kind.prefix + "-" + LocalDateTime.now().format(STAMP);
        for (int n = 1; ; n++) {
            Path file = directory.resolve(base + (n == 1 ? "" : "-" + n) + "." + kind.extension);
            try {
                return Files.createFile(file);
            } catch (FileAlreadyExistsException e) {
                // Same millisecond as an earlier snapshot: try the next suffix.
            }
        }
    }

    /** The output directory, for other files the server keeps there (network logs); see {@link #directory()}. */
    synchronized Path outputDirectory() throws IOException {
        return directory();
    }

    /**
     * The output directory, created with its {@code .gitignore} on first use. If the default one can't be
     * created (the client started the server in a read-only folder), falls back to the temp directory; a
     * directory the user configured is used or fails, never swapped.
     */
    private Path directory() throws IOException {
        if (dir != null) {
            return dir;
        }
        try {
            dir = prepare(configuredDir);
        } catch (IOException e) {
            if (dirConfigured) {
                throw e;
            }
            Path fallback = Path.of(System.getProperty("java.io.tmpdir"), "selenium-mcp").toAbsolutePath();
            log.warn("Cannot write page snapshots to {} ({}); using {}", configuredDir, e.getMessage(), fallback);
            dir = prepare(fallback);
        }
        return dir;
    }

    private static Path prepare(Path directory) throws IOException {
        Files.createDirectories(directory);
        Path gitignore = directory.resolve(".gitignore");
        if (!Files.exists(gitignore)) {
            Files.writeString(gitignore, "# Page snapshots written by selenium-mcp; not for version control.\n*\n",
                    StandardCharsets.UTF_8);
        }
        if (!Files.isWritable(directory)) {
            throw new IOException(directory + " is not writable");
        }
        return directory;
    }
}
