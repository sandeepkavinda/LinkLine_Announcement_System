package com.linkline.fam.service;

import com.linkline.fam.AppInfo;
import com.linkline.fam.model.AudioItem;
import com.linkline.fam.model.IntervalUnit;
import com.linkline.fam.model.RecurrenceType;
import com.linkline.fam.model.Schedule;
import com.linkline.fam.util.Fmt;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Moves schedules between computers. An export is one {@code .famx} file (a zip) holding the
 * schedules and the audio files they use; an import adds them to what is already here and never
 * deletes or changes existing schedules.
 */
public final class ScheduleTransferService {

    private static final Logger LOG = Logger.getLogger(ScheduleTransferService.class.getName());
    private static final String MANIFEST = "schedules.xml";
    private static final long MAX_AUDIO_BYTES = 300L * 1024 * 1024;

    public record ExportResult(int schedules, int audioFiles) {
    }

    /** What an import did. {@code problems} holds one readable line per thing that could not be imported. */
    public record ImportResult(int added, int duplicates, int audioAdded, int audioReused, List<String> problems) {
    }

    private final ScheduleService schedules;
    private final AudioLibraryService library;

    public ScheduleTransferService(ScheduleService schedules, AudioLibraryService library) {
        this.schedules = schedules;
        this.library = library;
    }

    // ---- export ---------------------------------------------------------------------------------

    public ExportResult export(Path target) throws Exception {
        List<Schedule> all = schedules.list();
        Map<Long, Integer> refs = new LinkedHashMap<>();
        Document doc = newDocument();
        Element root = doc.createElement("fam-schedules");
        root.setAttribute("format", "1");
        root.setAttribute("app", AppInfo.NAME + " " + AppInfo.VERSION);
        root.setAttribute("exported", LocalDateTime.now().withNano(0).format(Fmt.DB_DT));
        doc.appendChild(root);

        Map<Integer, AudioItem> audioByRef = new LinkedHashMap<>();
        for (Schedule s : all) {
            if (s.getAudioId() != null && !refs.containsKey(s.getAudioId())) {
                Optional<AudioItem> item = library.find(s.getAudioId());
                if (item.isPresent() && library.fileExists(item.get())) {
                    int ref = refs.size() + 1;
                    refs.put(s.getAudioId(), ref);
                    audioByRef.put(ref, item.get());
                }
            }
        }
        for (Map.Entry<Integer, AudioItem> e : audioByRef.entrySet()) {
            AudioItem a = e.getValue();
            Element el = doc.createElement("audio");
            el.setAttribute("ref", Integer.toString(e.getKey()));
            el.setAttribute("name", a.displayName());
            el.setAttribute("file", audioEntryName(e.getKey(), a));
            el.setAttribute("size", Long.toString(a.sizeBytes()));
            root.appendChild(el);
        }
        for (Schedule s : all) {
            Element el = doc.createElement("schedule");
            put(doc, el, "name", s.getName());
            put(doc, el, "description", s.getDescription());
            put(doc, el, "notes", s.getNotes());
            put(doc, el, "time", s.getTime().format(Fmt.DB_T));
            put(doc, el, "enabled", Boolean.toString(s.isEnabled()));
            put(doc, el, "recurrence", s.getRecurrence().name());
            put(doc, el, "daysMask", Integer.toString(s.getDaysMask()));
            put(doc, el, "intervalN", Integer.toString(s.getIntervalN()));
            put(doc, el, "intervalUnit", s.getIntervalUnit().name());
            put(doc, el, "startDate", s.getStartDate().format(Fmt.DB_D));
            put(doc, el, "endDate", s.getEndDate() == null ? "" : s.getEndDate().format(Fmt.DB_D));
            put(doc, el, "repeatCount", Integer.toString(s.getRepeatCount()));
            put(doc, el, "repeatGapSec", Integer.toString(s.getRepeatGapSec()));
            put(doc, el, "playCues", Boolean.toString(s.isPlayCues()));
            Integer ref = s.getAudioId() == null ? null : refs.get(s.getAudioId());
            put(doc, el, "audio", ref == null ? "" : ref.toString());
            root.appendChild(el);
        }

        try (OutputStream out = Files.newOutputStream(target); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(MANIFEST));
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.INDENT, "yes");
            t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            t.transform(new DOMSource(doc), new StreamResult(zip));
            zip.closeEntry();
            for (Map.Entry<Integer, AudioItem> e : audioByRef.entrySet()) {
                zip.putNextEntry(new ZipEntry(audioEntryName(e.getKey(), e.getValue())));
                Files.copy(library.fileOf(e.getValue()), zip);
                zip.closeEntry();
            }
        }
        return new ExportResult(all.size(), audioByRef.size());
    }

    private static String audioEntryName(int ref, AudioItem a) {
        return "audio/" + ref + "." + safeExtension(a.storedName());
    }

    private static String safeExtension(String fileName) {
        String ext = Fmt.extension(fileName).toLowerCase(Locale.ROOT);
        return ext.matches("[a-z0-9]{1,5}") ? ext : "dat";
    }

    private static void put(Document doc, Element parent, String tag, String value) {
        Element e = doc.createElement(tag);
        e.setTextContent(value == null ? "" : value);
        parent.appendChild(e);
    }

    private static Document newDocument() throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
    }

    // ---- import ---------------------------------------------------------------------------------

    public ImportResult importFrom(Path file) throws Exception {
        List<String> problems = new ArrayList<>();
        int audioAdded = 0;
        int audioReused = 0;
        int added = 0;
        int duplicates = 0;

        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry manifest = zip.getEntry(MANIFEST);
            if (manifest == null) {
                throw new IOException("This is not a FAM schedule export (schedules.xml is missing).");
            }
            Document doc;
            try (InputStream in = zip.getInputStream(manifest)) {
                doc = parse(in);
            }
            Element root = doc.getDocumentElement();
            if (!"fam-schedules".equals(root.getTagName())) {
                throw new IOException("This is not a FAM schedule export.");
            }

            // audio first: reuse what the library already has, import the rest
            Map<String, Long> audioIds = new HashMap<>();
            List<AudioItem> existing = library.list();
            Path tmpDir = Files.createTempDirectory("fam-import");
            try {
                for (Element a : children(root, "audio")) {
                    String ref = a.getAttribute("ref");
                    String name = a.getAttribute("name");
                    long size = parseLong(a.getAttribute("size"));
                    Optional<AudioItem> same = existing.stream()
                            .filter(x -> x.displayName().equalsIgnoreCase(name) && x.sizeBytes() == size)
                            .findFirst();
                    if (same.isPresent()) {
                        audioIds.put(ref, same.get().id());
                        audioReused++;
                        continue;
                    }
                    ZipEntry entry = zip.getEntry(a.getAttribute("file"));
                    if (entry == null || entry.isDirectory()) {
                        problems.add("Audio \"" + name + "\" is missing from the file.");
                        continue;
                    }
                    Path temp = tmpDir.resolve(cleanFileName(name) + "." + safeExtension(entry.getName()));
                    try (InputStream in = zip.getInputStream(entry)) {
                        copyLimited(in, temp);
                    } catch (IOException e) {
                        problems.add("Audio \"" + name + "\": " + e.getMessage());
                        continue;
                    }
                    AudioLibraryService.ImportResult r = library.importFiles(List.of(temp));
                    if (r.imported().isEmpty()) {
                        problems.add("Audio \"" + name + "\": " + String.join("; ", r.errors()));
                    } else {
                        audioIds.put(ref, r.imported().get(0).id());
                        audioAdded++;
                    }
                }
            } finally {
                deleteQuietly(tmpDir);
            }

            Set<String> known = new HashSet<>();
            for (Schedule s : schedules.list()) {
                known.add(key(s));
            }
            for (Element el : children(root, "schedule")) {
                String label = text(el, "name");
                try {
                    Schedule s = toSchedule(el, audioIds);
                    if (!known.add(key(s))) {
                        duplicates++;
                        continue;
                    }
                    schedules.save(s);
                    added++;
                    if (s.getAudioId() == null && !text(el, "audio").isEmpty()) {
                        problems.add("\"" + label + "\" was added without audio and is inactive.");
                    }
                } catch (RuntimeException e) {
                    LOG.log(Level.INFO, "Could not import schedule " + label, e);
                    problems.add("\"" + label + "\": " + e.getMessage());
                }
            }
        }
        return new ImportResult(added, duplicates, audioAdded, audioReused, problems);
    }

    private Schedule toSchedule(Element el, Map<String, Long> audioIds) {
        Schedule s = new Schedule();
        s.setName(text(el, "name"));
        s.setDescription(text(el, "description"));
        s.setNotes(text(el, "notes"));
        s.setTime(LocalTime.parse(text(el, "time"), Fmt.DB_T));
        s.setRecurrence(RecurrenceType.valueOf(text(el, "recurrence")));
        s.setDaysMask((int) parseLong(text(el, "daysMask")));
        s.setIntervalN((int) Math.max(1, parseLong(text(el, "intervalN"))));
        s.setIntervalUnit(IntervalUnit.valueOf(text(el, "intervalUnit")));
        s.setStartDate(LocalDate.parse(text(el, "startDate"), Fmt.DB_D));
        String end = text(el, "endDate");
        s.setEndDate(end.isEmpty() ? null : LocalDate.parse(end, Fmt.DB_D));
        s.setRepeatCount((int) Math.max(1, parseLong(text(el, "repeatCount"))));
        s.setRepeatGapSec((int) Math.max(0, parseLong(text(el, "repeatGapSec"))));
        s.setPlayCues(!"false".equals(text(el, "playCues")));
        Long audioId = audioIds.get(text(el, "audio"));
        s.setAudioId(audioId);
        s.setDeviceId(null); // output devices are specific to a computer: use FAM's announcement output
        s.setDeviceName(null);
        s.setEnabled("true".equals(text(el, "enabled")) && audioId != null);
        return s;
    }

    /** Two schedules with the same name, time and repeat pattern count as the same announcement. */
    private static String key(Schedule s) {
        return String.join("|", s.getName().strip().toLowerCase(Locale.ROOT), s.getTime().format(Fmt.DB_T),
                s.getRecurrence().name(), Integer.toString(s.getDaysMask()), Integer.toString(s.getIntervalN()),
                s.getIntervalUnit().name(), s.getStartDate().format(Fmt.DB_D));
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static Document parse(InputStream in) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setXIncludeAware(false);
        f.setExpandEntityReferences(false);
        DocumentBuilder b = f.newDocumentBuilder();
        return b.parse(in);
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> out = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node n = nodes.item(i);
            if (n instanceof Element e && e.getTagName().equals(tag)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String text(Element parent, String tag) {
        List<Element> found = children(parent, tag);
        return found.isEmpty() ? "" : found.get(0).getTextContent().strip();
    }

    private static long parseLong(String v) {
        try {
            return Long.parseLong(v.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String cleanFileName(String name) {
        String n = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip();
        if (n.isEmpty()) {
            n = "audio";
        }
        return n.length() > 80 ? n.substring(0, 80) : n;
    }

    private static void copyLimited(InputStream in, Path target) throws IOException {
        try (OutputStream out = Files.newOutputStream(target)) {
            byte[] buf = new byte[64 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_AUDIO_BYTES) {
                    throw new IOException("the audio file is larger than 300 MB");
                }
                out.write(buf, 0, n);
            }
        }
    }

    private static void deleteQuietly(Path dir) {
        try (var files = Files.list(dir)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                Files.deleteIfExists(p);
            }
            Files.deleteIfExists(dir);
        } catch (IOException e) {
            LOG.log(Level.FINE, "Could not remove the temporary import folder", e);
        }
    }
}