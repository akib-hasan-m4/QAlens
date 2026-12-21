package com.qalens.ingest.source;

import com.qalens.ingest.Dataset;
import com.qalens.ingest.DatasetProject;
import com.qalens.ingest.IngestException;
import com.qalens.ingest.ReadOptions;
import com.qalens.ingest.ReadStats;
import com.qalens.ingest.RequirementRecord;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.springframework.stereotype.Component;

/**
 * PURE, the public requirements dataset (Ferrari, Spagnolo and Gnesi, RE 2017, CC BY 4.0): the XML subset
 * ({@code requirements-xml.zip}, unpacked). Each {@code <req id="...">} element is one requirement; documents without
 * any are skipped and named in the report. One QAlens project is made per document.
 *
 * <p>The files are untrusted input, so the parser refuses DTDs and external entities (no XXE, no entity expansion).
 */
@Component
public class PureReader implements DatasetReader {

    private static final Pattern YEAR_PREFIX = Pattern.compile("^\\d{4}\\s*-\\s*");
    private static final Pattern REQ_PREFIX = Pattern.compile("^(REQ[-_ ]?\\d+[a-z]?)\\s*[:.)-]\\s*",
            Pattern.CASE_INSENSITIVE);
    private static final int TITLE_MAX = 200;

    @Override
    public String source() {
        return "pure";
    }

    @Override
    public Dataset read(Path folder, ReadOptions options) {
        if (!Files.isDirectory(folder)) {
            throw new IngestException("PURE folder not found: " + folder);
        }
        ReadStats stats = new ReadStats();
        List<DatasetProject> projects = new ArrayList<>();
        for (Path file : documents(folder)) {
            String stem = stem(file);
            if (!options.includes(stem)) {
                continue;
            }
            DatasetProject project = document(file, stem, options, stats);
            if (project == null) {
                continue;
            }
            if (project.requirements().isEmpty()) {
                stats.note("Skipped " + file.getFileName() + ": it has no <req> elements.");
            } else {
                projects.add(project);
            }
        }
        if (projects.isEmpty()) {
            throw new IngestException("No PURE document with <req> elements found in " + folder);
        }
        stats.note("Requirements are imported as APPROVED (they come from published specifications).");
        return new Dataset(source(), projects, stats);
    }

    private static List<Path> documents(Path folder) {
        try (Stream<Path> files = Files.walk(folder, 3)) {
            return files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml"))
                    .filter(p -> !p.getFileName().toString().startsWith("."))
                    .filter(p -> p.toString().indexOf("__MACOSX") < 0)
                    .sorted().toList();
        } catch (IOException e) {
            throw new IngestException("Cannot list " + folder, e);
        }
    }

    /** "2008 - keepass.xml" becomes "keepass"; "2007-ertms.xml" becomes "ertms". */
    static String stem(Path file) {
        String name = file.getFileName().toString();
        name = name.substring(0, name.length() - 4);
        return YEAR_PREFIX.matcher(name).replaceFirst("").trim();
    }

    /** Null when the file is not readable XML (the reason is noted). */
    private static DatasetProject document(Path file, String stem, ReadOptions options, ReadStats stats) {
        String key = stem.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        String prefix = "pure:" + key + ":";
        List<RequirementRecord> requirements = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        String docTitle = null;
        try (InputStream in = Files.newInputStream(file)) {
            XMLStreamReader xml = factory().createXMLStreamReader(in);
            int depth = 0;
            while (xml.hasNext()) {
                int event = xml.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    String name = xml.getLocalName();
                    if (name.equals("title") && depth == 2 && docTitle == null) {
                        docTitle = Text.oneLine(textOf(xml));
                        depth--;
                    } else if (name.equals("req")) {
                        String id = Text.clean(xml.getAttributeValue(null, "id"));
                        String text = Text.oneLine(textOf(xml));
                        depth--;
                        if (options.full(requirements.size())) {
                            continue;
                        }
                        stats.read();
                        if (text == null) {
                            stats.reject("<req> without text");
                            continue;
                        }
                        String base = id == null ? String.valueOf(requirements.size() + 1) : id;
                        int n = seen.merge(base, 1, Integer::sum);
                        String ref = n == 1 ? base : base + "#" + n;
                        if (n > 1) {
                            stats.warn("repeated <req> id within a document (numbered #2, #3, ...)");
                        }
                        requirements.add(requirement(prefix + ref, ref, text));
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                }
            }
            xml.close();
        } catch (IOException | XMLStreamException e) {
            stats.note("Skipped " + file.getFileName() + ": not readable XML (" + e.getMessage() + ").");
            return null;
        }
        String name = "PURE " + stem;
        String description = "Requirements from \"" + (docTitle == null ? stem : Text.truncate(docTitle, 300))
                + "\", PURE dataset (Ferrari et al. 2017, CC BY 4.0).";
        return new DatasetProject("pure:" + key, Text.truncate(name, 200), description, List.of(), requirements,
                List.of());
    }

    /** The requirement's own label ("REQ-12: ...") becomes its key; otherwise the XML id does. */
    private static RequirementRecord requirement(String sourceRef, String id, String text) {
        String extKey = "REQ-" + id;
        String body = text;
        Matcher m = REQ_PREFIX.matcher(text);
        if (m.find()) {
            extKey = m.group(1).toUpperCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
            body = text.substring(m.end());
            if (body.isBlank()) {
                body = text;
            }
        }
        return new RequirementRecord(sourceRef, Text.truncate(extKey, 50), title(body), text);
    }

    /** The first sentence, cut to fit a title. */
    static String title(String text) {
        int end = -1;
        for (int i = 0; i < text.length() - 1; i++) {
            char c = text.charAt(i);
            if ((c == '.' || c == ';' || c == '!' || c == '?') && Character.isWhitespace(text.charAt(i + 1))
                    && i >= 20) {
                end = i + 1;
                break;
            }
        }
        String first = end > 0 ? text.substring(0, end) : text;
        return Text.truncate(first, TITLE_MAX);
    }

    /** All character data under the current element, whatever the nesting (text_body, itemize, item...). */
    private static String textOf(XMLStreamReader xml) throws XMLStreamException {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        while (depth > 0 && xml.hasNext()) {
            int event = xml.next();
            switch (event) {
                case XMLStreamConstants.START_ELEMENT -> {
                    depth++;
                    sb.append(' ');
                }
                case XMLStreamConstants.END_ELEMENT -> {
                    depth--;
                    sb.append(' ');
                }
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> sb.append(xml.getText());
                default -> {
                }
            }
        }
        return sb.toString();
    }

    private static XMLInputFactory factory() {
        XMLInputFactory f = XMLInputFactory.newFactory();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        f.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        return f;
    }
}
