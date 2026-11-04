package com.eyue.reader.mobi;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Entities;
import org.w3c.dom.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;

/** Private EPUB boundary: retain libmobi's resource names/OPF ordering, normalize legacy HTML,
 * add EPUB 3 navigation, and reject incomplete graphs before atomically publishing the cache. */
final class EpubPackager {
    private static final String OPF = "http://www.idpf.org/2007/opf";
    private static final String XHTML = "http://www.w3.org/1999/xhtml";
    private static final String DC = "http://purl.org/dc/elements/1.1/";
    /** Attribute names a damaged MOBI stream may still legitimately produce. */
    private static final Pattern VALID_ATTRIBUTE = Pattern.compile("[a-z_:][-a-z0-9_:.]*");

    private static final Pattern CSS_URL = Pattern.compile("(?i)url\\(\\s*['\"]?([^)'\"]+)['\"]?\\s*\\)");
    private EpubPackager() {}

    static void write(File directory, File destination, Runnable checkActive) throws Exception {
        checkActive.run();
        if (destination.exists()) throw error(MobiConversionException.Reason.IO, "Destination already exists");
        Path base = directory.toPath().toRealPath();
        Path opfPath = base.resolve("content.opf");
        if (!Files.isRegularFile(opfPath)) throw error(MobiConversionException.Reason.CORRUPT, "libmobi did not reconstruct an OPF");
        Document packageDocument = xml(Files.readAllBytes(opfPath));
        Element packageElement = packageDocument.getDocumentElement();
        Element manifest = first(packageElement, OPF, "manifest");
        Element spine = first(packageElement, OPF, "spine");
        Element metadata = first(packageElement, OPF, "metadata");
        if (manifest == null || spine == null || metadata == null) throw error(MobiConversionException.Reason.CORRUPT, "Incomplete OPF");
        Map<String, Element> items = new LinkedHashMap<>();
        Set<Path> referencedFiles = new HashSet<>();
        NodeList manifestItems = manifest.getElementsByTagNameNS(OPF, "item");
        List<Path> html = new ArrayList<>();
        Path ncx = null;
        for (int i = 0; i < manifestItems.getLength(); i++) {
            checkActive.run();
            Element item = (Element) manifestItems.item(i);
            String id = item.getAttribute("id");
            if (id.isEmpty() || items.put(id, item) != null) throw error(MobiConversionException.Reason.CORRUPT, "Duplicate or missing manifest id");
            Path file = localFile(base, item.getAttribute("href"));
            if (!Files.isRegularFile(file)) throw error(MobiConversionException.Reason.RESOURCE_MISSING, "Missing manifest resource: " + item.getAttribute("href"));
            referencedFiles.add(file);
            String type = item.getAttribute("media-type");
            if (type.equals("application/xhtml+xml") || type.equals("text/html")) {
                item.setAttribute("media-type", "application/xhtml+xml");
                html.add(file);
            }
            if (type.equals("application/x-dtbncx+xml")) ncx = file;
        }
        NodeList readingOrder = spine.getElementsByTagNameNS(OPF, "itemref");
        if (readingOrder.getLength() == 0) throw error(MobiConversionException.Reason.CORRUPT, "Empty reading order");
        List<Element> orderedItems = new ArrayList<>();
        for (int i = 0; i < readingOrder.getLength(); i++) {
            Element item = items.get(((Element) readingOrder.item(i)).getAttribute("idref"));
            if (item == null || !item.getAttribute("media-type").equals("application/xhtml+xml")) throw error(MobiConversionException.Reason.CORRUPT, "Invalid reading order target");
            orderedItems.add(item);
        }
        // Screens the split parts we create, so a single omnibus resource becomes a normal
        // multi-chapter spine. Populated per source resource below.
        List<SplitPart> splitParts = new ArrayList<>();
        Map<Path, SplitTargets> splitTargets = new HashMap<>();
        // Source resources replaced by generated chapters; removed only once the package is verified.
        List<Path> staleResources = new ArrayList<>();
        for (Path path : html) {
            checkActive.run();
            // Old MOBI contains HTML rather than XML. jsoup closes legacy tags without flattening
            // the text, headings, embedded images, inline styles, or libmobi's rewritten links.
            // MOBI record boundaries leave NUL padding in the text stream. Left in place, jsoup
            // serializes it as &#x0;, which is not a legal XML character and fails validation.
            String originalHtml = stripControlPadding(readUtf8(path));
            // LIBMOBI hands back one resource for the whole book when the source has no internal
            // resource split. The publisher's own chapter boundaries are still in the markup as
            // <mbp:pagebreak>, so cut on those before parsing: parsing nine million characters in
            // one document is what made such books unopenable (see splitOnPagebreaks).
            SplitResult splitResult = splitOnPagebreaks(originalHtml);
            boolean split = splitResult.chunks().size() > 1;
            if (split) {
                splitTargets.put(path,
                    writeSplitChunks(base, path, splitResult, splitParts, referencedFiles, staleResources));
                continue;
            }
            var document = Jsoup.parse(normalizeAttributes(originalHtml));
            if (!Pattern.compile("<[A-Za-z][^>]*>").matcher(originalHtml).find()) {
                document.body().empty().appendElement("pre").attr("style", "white-space:pre-wrap").text(originalHtml);
            }
            document.outputSettings().charset(StandardCharsets.UTF_8).syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml);
            document.selectFirst("html").attr("xmlns", XHTML).attr("xmlns:epub", "http://www.idpf.org/2007/ops");
            normalizeLegacyLayout(document);
            for (var pagebreak : document.getElementsByTag("mbp:pagebreak")) {
                pagebreak.tagName("div").attr("style", "break-before:page;page-break-before:always;" + pagebreak.attr("style"));
            }
            document.select("svg").attr("xmlns", "http://www.w3.org/2000/svg");
            document.select("math").attr("xmlns", "http://www.w3.org/1998/Math/MathML");
            document.selectFirst("html").attr("xmlns:xlink", "http://www.w3.org/1999/xlink");
                if (document.selectFirst("head title") == null) document.head().appendElement("title").text("章节");
            else if (document.selectFirst("head title").text().isBlank()) document.selectFirst("head title").text("章节");
            for (var node : new ArrayList<>(document.childNodes())) if (node instanceof org.jsoup.nodes.DocumentType) node.remove();
            document.select("meta[charset]").remove();
            document.select("meta[http-equiv=content-type]").remove();
            for (var element : document.select("[src], [href], [poster], [data]")) {
                for (String attribute : List.of("src", "href", "poster", "data")) {
                    if (element.hasAttr(attribute)) verifyReference(base, element.attr(attribute), !attribute.equals("href") || element.tagName().equals("link"));
                }
            }
            for (var element : document.select("[style]")) verifyCss(base, element.attr("style"));
            for (var element : document.select("style")) verifyCss(base, element.data());
            byte[] normalized = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + document.outerHtml()).getBytes(StandardCharsets.UTF_8);
            xml(normalized); // Detect unbound namespaces/invalid XML before publishing an EPUB.
            Files.write(path, normalized);
        }
        try (var files = Files.list(base)) {
            for (Path path : files.collect(java.util.stream.Collectors.toList())) {
                checkActive.run();
                if (!path.getFileName().toString().equals("content.opf") && !referencedFiles.contains(path)) throw error(MobiConversionException.Reason.RESOURCE_MISSING, "Extracted resource absent from manifest: " + path.getFileName());
                if (path.toString().endsWith(".css")) verifyCss(base, readUtf8(path));
            }
        }
        for (Path stale : staleResources) {
            // The orphan check has run, so the replaced monolith can go; leaving it would ship the
            // whole book twice inside one EPUB.
            Files.deleteIfExists(stale);
            referencedFiles.remove(stale);
        }
        if (!splitParts.isEmpty()) {
            // Replace each monolithic resource in the manifest with its generated chapters, in the
            // same reading order the source item occupied. Keeping the split parts adjacent in the
            // spine is what makes cross-chapter TTS, search and position restore behave normally.
            spliceSplitParts(base, packageDocument, manifest, spine, items, splitParts, orderedItems);
        }
        Document navigation = newDocument();
        Element navHtml = navigation.createElementNS(XHTML, "html");
        navHtml.setAttribute("xmlns:epub", "http://www.idpf.org/2007/ops");
        navigation.appendChild(navHtml);
        Element head = child(navigation, navHtml, XHTML, "head");
        child(navigation, head, XHTML, "title").setTextContent("目录");
        Element body = child(navigation, navHtml, XHTML, "body");
        Element nav = child(navigation, body, XHTML, "nav");
        nav.setAttributeNS("http://www.idpf.org/2007/ops", "epub:type", "toc");
        Element list = child(navigation, nav, XHTML, "ol");
        boolean hasNcx = false;
        if (ncx != null) {
            Document ncxDocument = xml(Files.readAllBytes(ncx));
            if (!splitTargets.isEmpty()) {
                // The same target mapping serves the TOC and optional page/landmark lists.
                NodeList targets = ncxDocument.getDocumentElement().getElementsByTagNameNS("*", "content");
                for (int i = 0; i < targets.getLength(); i++) {
                    Element target = (Element) targets.item(i);
                    target.setAttribute("src", retargetSplitReference(ncx.getParent(), target.getAttribute("src"), splitTargets));
                }
                Files.write(ncx, serialize(ncxDocument));
            }
            Element navMap = first(ncxDocument.getDocumentElement(), "*", "navMap");
            if (navMap != null) hasNcx = appendNcx(navigation, list, navMap, base);
        }
        if (!hasNcx) {
            for (Element item : orderedItems) {
                Element link = child(navigation, child(navigation, list, XHTML, "li"), XHTML, "a");
                String href = item.getAttribute("href");
                link.setAttribute("href", href);
                var page = Jsoup.parse(readUtf8(localFile(base, href)));
                var heading = page.selectFirst("h1, h2, h3, title");
                link.setTextContent(heading == null || heading.text().isBlank() ? "章节 " + (list.getChildNodes().getLength()) : heading.text());
            }
        }
        if (ncx != null && !hasNcx) {
            // libmobi generates an empty NCX for books without an original TOC. Empty navMap is
            // invalid, so fill it from the preserved spine rather than publishing broken metadata.
            Document fallback = newDocument();
            String ncxNs = "http://www.daisy.org/z3986/2005/ncx/";
            Element root = fallback.createElementNS(ncxNs, "ncx"); fallback.appendChild(root); root.setAttribute("version", "2005-1");
            Element ncxHead = child(fallback, root, ncxNs, "head");
            Element uid = child(fallback, ncxHead, ncxNs, "meta"); uid.setAttribute("name", "dtb:uid");
            Element identifier = first(metadata, DC, "identifier"); uid.setAttribute("content", identifier == null ? "0" : identifier.getTextContent());
            child(fallback, child(fallback, root, ncxNs, "docTitle"), ncxNs, "text").setTextContent("目录");
            Element map = child(fallback, root, ncxNs, "navMap");
            for (int index = 0; index < orderedItems.size(); index++) {
                Element point = child(fallback, map, ncxNs, "navPoint"); point.setAttribute("id", "point-" + index); point.setAttribute("playOrder", String.valueOf(index + 1));
                child(fallback, child(fallback, point, ncxNs, "navLabel"), ncxNs, "text").setTextContent("章节 " + (index + 1));
                child(fallback, point, ncxNs, "content").setAttribute("src", orderedItems.get(index).getAttribute("href"));
            }
            Files.write(ncx, serialize(fallback));
        }
        NodeList guide = packageElement.getElementsByTagNameNS(OPF, "reference");
        for (int i = 0; i < guide.getLength(); i++) {
            Element reference = (Element) guide.item(i);
            reference.setAttribute("href", retargetSplitReference(base, reference.getAttribute("href"), splitTargets));
        }
        Files.write(base.resolve("nav.xhtml"), serialize(navigation));
        if (items.containsKey("eread-nav") || referencedFiles.contains(base.resolve("nav.xhtml"))) throw error(MobiConversionException.Reason.CORRUPT, "Navigation name collision");
        Element navItem = child(packageDocument, manifest, OPF, "item");
        navItem.setAttribute("id", "eread-nav");
        navItem.setAttribute("href", "nav.xhtml");
        navItem.setAttribute("media-type", "application/xhtml+xml");
        navItem.setAttribute("properties", "nav");
        packageElement.setAttribute("version", "3.0");
        NodeList dates = metadata.getElementsByTagNameNS(DC, "date");
        for (int i = 0; i < dates.getLength(); i++) {
            Element date = (Element) dates.item(i);
            if (date.hasAttributeNS(OPF, "event")) {
                String event = date.getAttributeNS(OPF, "event"); date.removeAttributeNS(OPF, "event");
                if (!date.hasAttribute("id")) date.setAttribute("id", "mobi-date-" + i);
                packageElement.setAttribute("prefix", (packageElement.getAttribute("prefix") + " mobi: urn:eyue:mobi:").trim());
                Element originalEvent = child(packageDocument, metadata, OPF, "meta"); originalEvent.setAttribute("property", "mobi:date-event"); originalEvent.setAttribute("refines", "#" + date.getAttribute("id")); originalEvent.setTextContent(event);
            }
        }
        if (first(metadata, DC, "language") == null) child(packageDocument, metadata, DC, "dc:language").setTextContent("und");
        Element modified = child(packageDocument, metadata, OPF, "meta");
        modified.setAttribute("property", "dcterms:modified");
        modified.setTextContent(Instant.now().toString().replaceFirst("\\.\\d+Z$", "Z"));
        Files.write(opfPath, serialize(packageDocument));
        checkActive.run();
        Path target = destination.toPath().toAbsolutePath();
        Path temporary = Files.createTempFile(target.getParent(), ".epub-", ".tmp");
        try {
            try (FileOutputStream stream = new FileOutputStream(temporary.toFile()); ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(stream))) {
                byte[] mime = "application/epub+zip".getBytes(StandardCharsets.US_ASCII);
                ZipEntry mimetype = new ZipEntry("mimetype");
                CRC32 crc = new CRC32(); crc.update(mime);
                mimetype.setMethod(ZipEntry.STORED); mimetype.setSize(mime.length); mimetype.setCompressedSize(mime.length); mimetype.setCrc(crc.getValue());
                zip.putNextEntry(mimetype); zip.write(mime); zip.closeEntry();
                zip.putNextEntry(new ZipEntry("META-INF/container.xml"));
                zip.write(("<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                try (var files = Files.list(base)) {
                    for (Path path : files.sorted().collect(java.util.stream.Collectors.toList())) {
                        checkActive.run();
                        zip.putNextEntry(new ZipEntry("OEBPS/" + path.getFileName()));
                        try (InputStream input = Files.newInputStream(path)) {
                            byte[] buffer = new byte[65536]; int length;
                            while ((length = input.read(buffer)) != -1) { checkActive.run(); zip.write(buffer, 0, length); }
                        }
                        zip.closeEntry();
                    }
                }
                zip.finish(); zip.flush(); stream.getFD().sync();
            }
            checkActive.run();
            publish(temporary, target, checkActive);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static synchronized void publish(Path temporary, Path target, Runnable checkActive) throws Exception {
        // Android's non-atomic Files.move checks the target before rename, so concurrent MOBI
        // conversions must share this lock to keep that check and publication from racing. The
        // staging file is in the target directory; default move keeps the complete ZIP together
        // and, without REPLACE_EXISTING, leaves a prior cache untouched.
        checkActive.run();
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw error(MobiConversionException.Reason.IO, "Destination already exists");
        }
        Files.move(temporary, target);
    }

    private static boolean appendNcx(Document document, Element list, Element source, Path base) throws Exception {
        boolean added = false;
        for (Node node = source.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element point) || !"navPoint".equals(point.getLocalName())) continue;
            Element content = first(point, "*", "content"), label = first(point, "*", "text");
            if (content == null) throw error(MobiConversionException.Reason.CORRUPT, "NCX entry has no target");
            String href = content.getAttribute("src");
            verifyReference(base, href, true);
            Element li = child(document, list, XHTML, "li");
            Element link = child(document, li, XHTML, "a"); link.setAttribute("href", href); link.setTextContent(label == null ? href : label.getTextContent());
            Element nested = document.createElementNS(XHTML, "ol");
            if (appendNcx(document, nested, point, base)) li.appendChild(nested);
            added = true;
        }
        return added;
    }
    private static void verifyCss(Path base, String css) throws Exception {
        var matcher = CSS_URL.matcher(css);
        while (matcher.find()) verifyReference(base, matcher.group(1).trim(), true);
    }
    private static void verifyReference(Path base, String reference, boolean resource) throws Exception {
        if (reference.isBlank() || reference.startsWith("#") || reference.startsWith("data:")) return;
        URI uri;
        try { uri = URI.create(reference.replace(" ", "%20")); }
        catch (IllegalArgumentException e) { throw error(MobiConversionException.Reason.CORRUPT, "Invalid resource URI: " + reference); }
        if (uri.isAbsolute() || reference.startsWith("//")) {
            if (resource) throw error(MobiConversionException.Reason.UNSUPPORTED, "Resource requires external access: " + reference);
            return;
        }
        if (!Files.isRegularFile(localFile(base, reference))) throw error(MobiConversionException.Reason.RESOURCE_MISSING, "Unresolved reference: " + reference);
    }
    private static Path localFile(Path base, String href) throws MobiConversionException {
        try {
            URI uri = URI.create(href.replace(" ", "%20"));
            if (uri.isAbsolute() || uri.getPath() == null || uri.getPath().isEmpty()) throw new IllegalArgumentException();
            Path path = base.resolve(uri.getPath()).normalize();
            if (!path.startsWith(base) || Files.isSymbolicLink(path)) throw new IllegalArgumentException();
            return path;
        } catch (IllegalArgumentException e) { throw error(MobiConversionException.Reason.CORRUPT, "Unsafe resource URI: " + href); }
    }
    private static void normalizeLegacyLayout(org.jsoup.nodes.Document document) {
        document.select("guide, metadata, dc-metadata").unwrap();
        for (var reference : document.select("reference")) {
            reference.tagName("a");
            if (reference.hasAttr("type")) reference.attr("data-mobi-reference-type", reference.attr("type")).removeAttr("type");
        }
        for (var element : document.getAllElements()) {
            String tag = element.tagName();
            if (tag.equals("font")) {
                if (element.hasAttr("color")) css(element, "color", element.attr("color"));
                if (element.hasAttr("face")) css(element, "font-family", element.attr("face"));
                if (element.hasAttr("size")) {
                    String size = element.attr("size");
                    try {
                        int number = Integer.parseInt(size);
                        double em = size.startsWith("+") || size.startsWith("-") ? Math.pow(1.2, number) : new double[]{0.6, 0.8, 1, 1.2, 1.5, 2, 3}[Math.max(1, Math.min(7, number)) - 1];
                        css(element, "font-size", em + "em");
                    } catch (NumberFormatException ignored) { css(element, "font-size", size); }
                }
                element.removeAttr("color").removeAttr("face").removeAttr("size").tagName("span");
            } else if (tag.equals("center")) { element.tagName("div"); css(element, "text-align", "center"); }
            else if (tag.equals("big")) { element.tagName("span"); css(element, "font-size", "larger"); }
            else if (tag.equals("tt")) { element.tagName("span"); css(element, "font-family", "monospace"); }
            else if (tag.equals("strike")) element.tagName("s");
            else if (tag.equals("nobr")) { element.tagName("span"); css(element, "white-space", "nowrap"); }
            if (element.hasAttr("align")) { css(element, "text-align", element.attr("align")); element.removeAttr("align"); }
            if (element.hasAttr("valign")) { css(element, "vertical-align", element.attr("valign")); element.removeAttr("valign"); }
            if (element.hasAttr("bgcolor")) { css(element, "background-color", element.attr("bgcolor")); element.removeAttr("bgcolor"); }
            if (element.hasAttr("border")) { css(element, "border", length(element.attr("border")) + " solid"); element.removeAttr("border"); }
            for (String dimension : List.of("width", "height")) {
                if (element.hasAttr(dimension) && !Set.of("img", "video", "iframe", "canvas", "embed", "object", "input", "svg").contains(element.tagName())) {
                    // MOBI paragraph hints describe indentation and space before the text.
                    // A CSS width/height would collapse or overlap the quote's content box.
                    boolean paragraph = element.tagName().equals("p") || element.tagName().equals("blockquote");
                    String property = paragraph ? (dimension.equals("width") ? "text-indent" : "margin-top") : dimension;
                    css(element, property, length(element.attr(dimension))); element.removeAttr(dimension);
                }
            }
            for (String obsolete : List.of("filepos", "recindex", "aid", "hspace", "vspace", "cellpadding", "cellspacing")) {
                if (element.hasAttr(obsolete)) {
                    if (obsolete.equals("hspace")) { css(element, "margin-left", length(element.attr(obsolete))); css(element, "margin-right", length(element.attr(obsolete))); }
                    if (obsolete.equals("vspace")) { css(element, "margin-top", length(element.attr(obsolete))); css(element, "margin-bottom", length(element.attr(obsolete))); }
                    if (obsolete.equals("cellspacing")) css(element, "border-spacing", length(element.attr(obsolete)));
                    if (obsolete.equals("cellpadding")) { for (var cell : element.select("td, th")) css(cell, "padding", length(element.attr(obsolete))); }
                    element.removeAttr(obsolete);
                }
            }
            if (element.tagName().equals("img") && !element.hasAttr("alt")) element.attr("alt", "");
        }
    }
    private static String length(String value) { return value.matches("[0-9]+(?:\\.[0-9]+)?") ? value + "px" : value; }
    private static void css(org.jsoup.nodes.Element element, String property, String value) { element.attr("style", property + ":" + value + ";" + element.attr("style")); }
    /** libmobi replaces MOBI7 filepos/recindex by appending href/src. The rewritten final
     * attribute must win; browser/HTML parsers otherwise retain the obsolete first value. */
    private static String normalizeAttributes(String markup) {
        StringBuilder result = new StringBuilder(markup.length());
        // A name must start with a letter/underscore: MOBI streams contain byte damage that leaves
            // value fragments in attribute position, and accepting them produces junk like `_="`.
            Pattern attribute = Pattern.compile("([A-Za-z_:][-\\w:.]*)(\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+))?");
        int cursor = 0;
        while (cursor < markup.length()) {
            int start = markup.indexOf('<', cursor);
            if (start < 0) { result.append(markup, cursor, markup.length()); break; }
            result.append(markup, cursor, start);
            int nameEnd = start + 1;
            if (nameEnd >= markup.length() || !Character.isLetter(markup.charAt(nameEnd))) { result.append('<'); cursor = start + 1; continue; }
            while (nameEnd < markup.length() && !Character.isWhitespace(markup.charAt(nameEnd)) && markup.charAt(nameEnd) != '>' && markup.charAt(nameEnd) != '/') nameEnd++;
            char quote = 0; int end = nameEnd;
            for (; end < markup.length(); end++) {
                char c = markup.charAt(end);
                if (quote != 0) { if (c == quote) quote = 0; }
                else if (c == '\"' || c == '\'') quote = c;
                else if (c == '>') break;
            }
            if (end == markup.length()) { result.append(markup, start, end); break; }
            String attributes = markup.substring(nameEnd, end);
            Map<String, String> values = new LinkedHashMap<>();
            var matcher = attribute.matcher(attributes);
            while (matcher.find()) {
                String name = matcher.group(1).toLowerCase(Locale.ROOT);
                // MOBI byte damage can leave value fragments where a name belongs. Accepting them
                // yields attributes like `2pt=` or `ustify=`, which make the XHTML unparsable.
                if (!VALID_ATTRIBUTE.matcher(name).matches()) continue;
                values.put(name, matcher.group(2) == null ? "" : matcher.group(2));
            }
            result.append(markup, start, nameEnd);
            values.forEach((name, value) -> result.append(' ').append(name).append(value));
            if (attributes.trim().endsWith("/")) result.append('/');
            result.append('>'); cursor = end + 1;
        }
        return result.toString();
    }
    private static String readUtf8(Path path) throws IOException { return new String(Files.readAllBytes(path), StandardCharsets.UTF_8); }
    private static Document xml(byte[] bytes) throws Exception {
        // libmobi emits UTF-8 XML without DTDs. Reject declarations before parsing, independent
        // of which optional hardening features Android's XML provider happens to implement.
        for (byte value : bytes) if (value == 0) throw error(MobiConversionException.Reason.CORRUPT, "Unexpected NUL in reconstructed XML");
        String markup = new String(bytes, StandardCharsets.UTF_8);
        if (Pattern.compile("(?i)<!\\s*(?:DOCTYPE|ENTITY)\\b").matcher(markup).find()) throw error(MobiConversionException.Reason.CORRUPT, "External/entity declarations are forbidden in reconstructed XML");
        var builder = factory().newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> new org.xml.sax.InputSource(new StringReader("")));
        return builder.parse(new ByteArrayInputStream(bytes));
    }

    /** One generated chapter resource that must replace part of the source spine. */
    private record SplitPart(String sourceHref, String href, String title) {}

    /**
     * Publisher chapter boundaries inside a MOBI HTML stream. foliate-js cuts at the same marker for
     * the same reason: a single resource holding a whole omnibus cannot be laid out at once.
     * Non-greedy over quoted attribute values so a stray `>` inside an attribute cannot mislead it.
     */
    private static final Pattern ANCHOR_ID = Pattern.compile(
        "<[a-zA-Z][^>]*\\b(?:id|name)\\s*=\\s*[\"']([^\"']+)[\"']",
        Pattern.CASE_INSENSITIVE);

    private static final Pattern PAGEBREAK = Pattern.compile(
        "<\\s*(?:mbp:)?pagebreak\\b[^>]*>", Pattern.CASE_INSENSITIVE);

    /**
     * Splits {@code html} at pagebreak markers. Returns a single-element list when there is nothing
     * to split, so callers can keep the untouched fast path for ordinary books.
     *
     * Each chunk keeps the original document prologue (everything before the first marker, minus
     * the markers themselves) so stylesheet/head references survive, and re-opens a body for the
     * following chunks.
     */
    /** Result of a pagebreak split: the generated chapters and each one's byte range in the source. */
    private record SplitResult(List<String> chunks, List<int[]> byteRanges) {}

    private static SplitResult splitOnPagebreaks(String html) {
        var markers = new ArrayList<int[]>();
        var matcher = PAGEBREAK.matcher(html);
        while (matcher.find()) markers.add(new int[]{matcher.start(), matcher.end()});
        if (markers.isEmpty()) return new SplitResult(List.of(html), List.of());
        int bodyOpen = indexOfIgnoreCase(html, "<body");
        if (bodyOpen < 0) return new SplitResult(List.of(html), List.of());
        bodyOpen = html.indexOf('>', bodyOpen);
        if (bodyOpen < 0) return new SplitResult(List.of(html), List.of());
        bodyOpen += 1;
        String prologue = html.substring(0, bodyOpen);
        int bodyClose = lastIndexOfIgnoreCase(html, "</body");
        // Always close with our own trailer. Whatever follows </body> in the source is padding the
        // MOBI record boundaries left behind (NULs, stray bytes); copying it would leave the last
        // chunk malformed and make every generated file differ in shape from a normal chapter.
        String epilogue = "</body></html>";
        var chunks = new ArrayList<String>(markers.size() + 1);
        // Byte offset of each chunk's body content within the original stream. MOBI links address
        // positions with `filepos`, so these ranges are what let a cut stream keep working links.
        var ranges = new ArrayList<int[]>(markers.size() + 1);
        int cursor = bodyOpen;
        for (int[] marker : markers) {
            if (marker[0] < cursor) continue;
            ranges.add(new int[]{cursor, marker[0]});
            chunks.add(finishChunk(prologue, html.substring(cursor, marker[0]), epilogue));
            cursor = marker[1];
        }
        int tail = bodyClose < 0 ? html.length() : Math.min(bodyClose, html.length());
        ranges.add(new int[]{cursor, tail});
        chunks.add(finishChunk(prologue, html.substring(cursor, tail), epilogue));
        // A marker at the very start produces an empty leading chunk; drop those, they only add
        // blank pages to the spine.
        for (int i = chunks.size() - 1; i >= 0; i--) {
            int[] range = ranges.get(i);
            String body = html.substring(range[0], range[1]);
            if (!hasReadableContent(body) && !SPLIT_BODY_RESOURCE.matcher(body).find() &&
                !ANCHOR_ID.matcher(body).find()) { chunks.remove(i); ranges.remove(i); }
        }
        // One chunk means nothing was actually cut; hand back the original so the caller keeps its
        // untouched fast path rather than re-serializing an identical document.
        if (chunks.size() <= 1) return new SplitResult(List.of(html), List.of());
        // `filepos` is a byte offset into the decompressed stream, and the CJK text costs three
        // bytes per character, so character ranges cannot be compared with it directly. Convert
        // here, where the prologue and body origin are still in scope.
        long prologueBytes = utf8Length(prologue);
        var byteRanges = new ArrayList<int[]>(ranges.size());
        for (int[] range : ranges) {
            long start = prologueBytes + utf8Length(html.substring(bodyOpen, range[0]));
            long end = start + utf8Length(html.substring(range[0], range[1]));
            byteRanges.add(new int[]{(int) start, (int) end});
        }
        return new SplitResult(chunks, byteRanges);
    }

    private static String finishChunk(String prologue, String body, String epilogue) {
        return prologue + body + epilogue;
    }

    /**
     * True when a chunk carries any non-markup text. Deliberately a cheap strip rather than a jsoup
     * parse: this runs once per generated chapter, and parsing every chunk twice would undercut the
     * very cost the split exists to avoid.
     */
    private static final Pattern SPLIT_BODY_RESOURCE = Pattern.compile(
        "<(?:img|svg|image|video|audio|object|embed)\\b", Pattern.CASE_INSENSITIVE);

    private static boolean hasReadableContent(String chunk) {
        boolean inTag = false;
        for (int i = 0; i < chunk.length(); i++) {
            char c = chunk.charAt(i);
            if (c == '<') inTag = true;
            else if (c == '>') inTag = false;
            else if (!inTag && !Character.isWhitespace(c)) return true;
        }
        return false;
    }

    private static int indexOfIgnoreCase(String haystack, String needle) {
        return haystack.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
    }

    private static int lastIndexOfIgnoreCase(String haystack, String needle) {
        return haystack.toLowerCase(Locale.ROOT).lastIndexOf(needle.toLowerCase(Locale.ROOT));
    }


    /**
     * Writes each chunk as its own xhtml resource next to the source and records how to splice them
     * into the package document. The source file is deleted afterwards so the stale monolithic
     * resource cannot be packaged alongside its replacements.
     */
    private static SplitTargets writeSplitChunks(Path base, Path source, SplitResult splitResult,
            List<SplitPart> out, Set<Path> generatedResources, List<Path> staleResources) throws Exception {
        List<String> chunks = splitResult.chunks();
        List<int[]> byteRanges = splitResult.byteRanges();
        String name = source.getFileName().toString();
        String stem = name.replaceFirst("\\.[^.]*$", "");
        List<String> hrefs = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) hrefs.add(stem + "-" + (i + 1) + ".xhtml");
        // Links in a MOBI body point at positions inside the one original resource. After the cut
        // those positions live in other files, so map every anchor id to the file that now owns it.
        Map<String, String> anchorOwners = new HashMap<>();
        for (int i = 0; i < chunks.size(); i++) {
            var ids = ANCHOR_ID.matcher(chunks.get(i));
            while (ids.find()) anchorOwners.putIfAbsent(ids.group(1), hrefs.get(i));
        }
        // MOBI addresses positions as `filepos` byte offsets into the whole text stream, not as
        // element ids. Now that the stream is cut, resolve each offset to the chunk containing it
        // and record that under the offset key, so links survive the split.
        // `filepos` is a byte offset into the decompressed text stream, while our ranges are
        // character offsets (UTF-8 CJK costs three bytes per character, so the two differ ~2x).
        // Convert each range boundary to bytes before matching.
        Map<String, String> fileposOwners = new HashMap<>();
        List<Set<String>> localFilepos = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) localFilepos.add(new LinkedHashSet<>());
        for (String offset : FILEPOS_OFFSETS(chunks)) {
            long value = parseFilepos(offset);
            for (int i = 0; i < byteRanges.size(); i++) {
                int[] range = byteRanges.get(i);
                if (value >= range[0] && value < range[1]) {
                    fileposOwners.put(offset, hrefs.get(i));
                    localFilepos.get(i).add(offset);
                    break;
                }
            }
        }
        for (int i = 0; i < chunks.size(); i++) {
            String href = hrefs.get(i);
            Path target = base.resolve(href);
            if (target.equals(source)) throw error(
                MobiConversionException.Reason.IO, "Split target collides with source resource");
            String normalized = normalizeChapter(chunks.get(i), anchorOwners, fileposOwners,
                localFilepos.get(i), name);
            // Files.writeString is Java 11 / API 33+; minSdk here is 28, so write bytes.
            Files.write(target, normalized.getBytes(StandardCharsets.UTF_8));
            // Registered here rather than after the manifest splice: the orphan-resource check runs
            // before the splice and would otherwise flag every generated chapter as unreferenced.
            generatedResources.add(target);
            out.add(new SplitPart(name, href, chapterTitle(normalized, i + 1)));
        }
        // The source resource is left in place for now: the orphan check below still reads the
        // directory, and a half-written EPUB must never be produced by deleting first.
        staleResources.add(source);
        return new SplitTargets(hrefs.get(0), anchorOwners);
    }

    private record SplitTargets(String first, Map<String, String> anchors) {}

    private static String retargetSplitReference(Path parent, String reference, Map<Path, SplitTargets> targets) {
        if (targets.isEmpty() || reference.isBlank()) return reference;
        URI uri;
        try { uri = URI.create(reference.replace(" ", "%20")); }
        catch (IllegalArgumentException invalid) { return reference; }
        if (uri.isAbsolute() || uri.getAuthority() != null || uri.getPath() == null || uri.getPath().isEmpty())
            return reference;
        SplitTargets target = targets.get(parent.resolve(uri.getPath()).normalize());
        if (target == null) return reference;
        String fragment = uri.getFragment();
        String owner = fragment == null ? null : target.anchors().get(fragment);
        // Keep a usable entry point for an original bookmark whose fragment never existed.
        String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
        return owner == null ? target.first() + query : owner + query + "#" + uri.getRawFragment();
    }

    /** Human-readable label for the generated chapter, used by the navigation document. */
    private static String chapterTitle(String chunk, int ordinal) {
        var doc = Jsoup.parse(chunk);
        for (String selector : List.of("h1", "h2", "h3", "title")) {
            var element = doc.selectFirst(selector);
            if (element != null && !element.text().isBlank()) return element.text().trim();
        }
        String text = doc.body().text().trim();
        if (!text.isBlank()) return text.length() > 24 ? text.substring(0, 24) + "…" : text;
        return "第 " + ordinal + " 节";
    }


    /**
     * Swaps each split source resource for the chapters generated from it, preserving the position
     * it held in the spine. The source manifest item and itemref are removed; one item/itemref per
     * chapter is added in their place.
     */
    private static void spliceSplitParts(Path base, Document packageDocument, Element manifest, Element spine,
            Map<String, Element> items, List<SplitPart> parts, List<Element> orderedItems) throws Exception {
        Map<String, List<SplitPart>> bySource = new LinkedHashMap<>();
        for (SplitPart part : parts) bySource.computeIfAbsent(part.sourceHref(), key -> new ArrayList<>()).add(part);

        for (var entry : bySource.entrySet()) {
            Element sourceItem = null;
            for (Element item : items.values()) {
                if (localFile(base, item.getAttribute("href")).equals(base.resolve(entry.getKey()))) { sourceItem = item; break; }
            }
            if (sourceItem == null) throw error(MobiConversionException.Reason.CORRUPT,
                "Split source absent from manifest: " + entry.getKey());
            String sourceId = sourceItem.getAttribute("id");
            Element sourceRef = null;
            NodeList refs = spine.getElementsByTagNameNS(OPF, "itemref");
            for (int i = 0; i < refs.getLength(); i++) {
                Element ref = (Element) refs.item(i);
                if (sourceId.equals(ref.getAttribute("idref"))) { sourceRef = ref; break; }
            }
            if (sourceRef == null) throw error(MobiConversionException.Reason.CORRUPT,
                "Split source absent from spine: " + entry.getKey());

            Node insertPoint = sourceRef;
            var addedItems = new ArrayList<Element>();
            for (int i = 0; i < entry.getValue().size(); i++) {
                SplitPart part = entry.getValue().get(i);
                String id = sourceId + "-" + (i + 1);
                Element item = packageDocument.createElementNS(OPF, "item");
                item.setAttribute("id", id);
                item.setAttribute("href", part.href());
                item.setAttribute("media-type", "application/xhtml+xml");
                manifest.appendChild(item);
                items.put(id, item);
                Element ref = packageDocument.createElementNS(OPF, "itemref");
                ref.setAttribute("idref", id);
                spine.insertBefore(ref, insertPoint.getNextSibling());
                insertPoint = ref;
                addedItems.add(item);
            }
            // Keep the reading order the navigation builder walks in step with the spine, otherwise
            // it would try to read the deleted monolith when labelling each entry.
            int at = orderedItems.indexOf(sourceItem);
            if (at >= 0) { orderedItems.remove(at); orderedItems.addAll(at, addedItems); }
            manifest.removeChild(sourceItem);
            items.remove(sourceId);
            spine.removeChild(sourceRef);
        }
    }






    /**
     * Applies the single-resource normalization to a generated chapter and, in the same pass,
     * points links that used to jump inside the source resource at the file that now owns the
     * anchor. One parse and one serialize per chapter: parsing twice would eat the split's win.
     */
    private static String normalizeChapter(String html, Map<String, String> anchorOwners,
            Map<String, String> fileposOwners, Set<String> localFilepos,
            String sourceResource) throws Exception {
        var document = Jsoup.parse(normalizeAttributes(html));
        document.outputSettings().charset(StandardCharsets.UTF_8)
            .syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
            .escapeMode(Entities.EscapeMode.xhtml);
        document.selectFirst("html").attr("xmlns", XHTML).attr("xmlns:epub", "http://www.idpf.org/2007/ops");
        document.selectFirst("html").attr("xmlns:xlink", "http://www.w3.org/1999/xlink");
        // Resolve filepos links BEFORE normalizeLegacyLayout strips the obsolete attribute, and
        // insert the matching anchors so a jump lands on the right chapter rather than the top.
        for (var anchor : document.select("a[filepos]")) {
            String offset = anchor.attr("filepos");
            String owner = fileposOwners.get(offset);
            anchor.removeAttr("filepos");
            if (owner != null) anchor.attr("href", owner + "#filepos" + offset);
        }
        // Place the anchor for offsets this chunk owns, so the incoming link lands here.
        for (String offset : localFilepos) {
            if (document.selectFirst("a[id=filepos" + offset + "]") == null) {
                document.body().prependChild(document.createElement("a").attr("id", "filepos" + offset));
            }
        }
        normalizeLegacyLayout(document);
        for (var pagebreak : document.getElementsByTag("mbp:pagebreak")) {
            pagebreak.tagName("div").attr("style", "break-before:page;page-break-before:always;" + pagebreak.attr("style"));
        }
        document.select("svg").attr("xmlns", "http://www.w3.org/2000/svg");
        document.select("math").attr("xmlns", "http://www.w3.org/1998/Math/MathML");
        for (var anchor : document.select("a[href]")) {
            String href = anchor.attr("href");
            int hash = href.indexOf('#');
            if (hash < 0 || hash == href.length() - 1) continue;
            String file = href.substring(0, hash);
            // libmobi rewrites MOBI filepos links into `source.html#offset` before we split, so a
            // link can name the source resource explicitly. Both forms must be retargeted; only
            // genuinely external URLs and package references are left alone.
            if (!file.isEmpty() && !file.equalsIgnoreCase(sourceResource)) continue;
            String fragment = href.substring(hash + 1);
            String owner = anchorOwners.get(fragment);
            if (owner != null) anchor.attr("href", owner + "#" + fragment);
        }
        // Place the matching anchor at the chunk start that owns each offset, so the link lands on
        // the right chapter rather than the top of the book.
        if (document.selectFirst("head title") == null) document.head().appendElement("title").text("章节");
        else if (document.selectFirst("head title").text().isBlank()) document.selectFirst("head title").text("章节");
        for (var node : new ArrayList<>(document.childNodes())) if (node instanceof org.jsoup.nodes.DocumentType) node.remove();
        document.select("meta[charset]").remove();
        document.select("meta[http-equiv=content-type]").remove();
        sanitizeTagNames(document);
        byte[] bytes = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + document.outerHtml()).getBytes(StandardCharsets.UTF_8);
        try {
            xml(bytes);
        } catch (Exception invalid) {
            // Some MOBI streams carry byte damage that survives every normalization: tag names
            // fuse with attribute text ("fon2ptustify"), producing markup XML cannot accept. Rather
            // than fail the whole book, drop the broken tags' markup and keep their text.
            var recovered = Jsoup.parse(new String(bytes, StandardCharsets.UTF_8));
            recovered.outputSettings().charset(StandardCharsets.UTF_8)
                .syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
                .escapeMode(Entities.EscapeMode.xhtml);
            recovered.selectFirst("html").attr("xmlns", XHTML).attr("xmlns:epub", "http://www.idpf.org/2007/ops");
            byte[] retry = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + recovered.outerHtml())
                .getBytes(StandardCharsets.UTF_8);
            xml(retry);
            bytes = retry;
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }


    private static final Pattern FILEPOS_ATTR = Pattern.compile(
        "\\bfilepos\\s*=\\s*[\"']?(\\d+)", Pattern.CASE_INSENSITIVE);

    /** Every distinct {@code filepos} offset referenced anywhere in the generated chunks. */
    private static Set<String> FILEPOS_OFFSETS(List<String> chunks) {
        var offsets = new LinkedHashSet<String>();
        for (String chunk : chunks) {
            var matcher = FILEPOS_ATTR.matcher(chunk);
            while (matcher.find()) offsets.add(matcher.group(1));
        }
        return offsets;
    }

    /** MOBI writes filepos values both zero-padded and bare; both mean the same byte offset. */
    private static long parseFilepos(String offset) {
        try {
            return Long.parseLong(offset);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }


    /** UTF-8 byte length of a string, matching how the MOBI text stream is addressed. */
    private static long utf8Length(String text) {
        long bytes = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x80) bytes += 1;
            else if (c < 0x800) bytes += 2;
            else if (Character.isHighSurrogate(c) && i + 1 < text.length()
                && Character.isLowSurrogate(text.charAt(i + 1))) { bytes += 4; i++; }
            else bytes += 3;
        }
        return bytes;
    }


    /**
     * Removes the NUL padding and other C0 control characters (except tab/newline/carriage return)
     * that MOBI record boundaries leave behind. XML 1.0 forbids them, so a chapter containing one
     * cannot be serialized as XHTML.
     */
    private static String stripControlPadding(String text) {
        if (text.indexOf('\u0000') < 0 && text.indexOf('\u0001') < 0) return text;
        var out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean legal = c == '\t' || c == '\n' || c == '\r'
                || (c >= 0x20 && c != 0x7F && c != 0xFFFD) || c >= 0x80;
            if (legal) out.append(c);
        }
        return out.toString();
    }


    /**
     * Renames tag names XML cannot accept. Damaged MOBI streams fuse a tag with the following
     * attributes ("fon2ptustify"), which no parser will take; the text inside is still good, so the
     * element is demoted to a neutral inline span rather than dropped.
     */
    private static void sanitizeTagNames(org.jsoup.nodes.Document document) {
        for (var element : new ArrayList<>(document.getAllElements())) {
            String tag = element.tagName();
            if (VALID_TAG.matcher(tag).matches()) continue;
            element.tagName("span");
        }
    }

    /** XML element names: a letter or underscore, then letters/digits/hyphen/underscore/dot/colon. */
    private static final Pattern VALID_TAG = Pattern.compile("[A-Za-z_][-A-Za-z0-9_.:]*");

    private static Document newDocument() throws Exception { return factory().newDocumentBuilder().newDocument(); }
    private static DocumentBuilderFactory factory() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        for (String feature : List.of("http://xml.org/sax/features/external-general-entities", "http://xml.org/sax/features/external-parameter-entities", "http://apache.org/xml/features/nonvalidating/load-external-dtd")) {
            try { factory.setFeature(feature, false); }
            catch (javax.xml.parsers.ParserConfigurationException ignored) { /* Provider-independent checks live in xml(). */ }
        }
        try { factory.setXIncludeAware(false); } catch (UnsupportedOperationException ignored) { }
        factory.setExpandEntityReferences(false);
        return factory;
    }
    private static byte[] serialize(Document document) throws Exception {
        TransformerFactory factory = TransformerFactory.newInstance();
        try { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", ""); factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalStylesheet", ""); }
        catch (IllegalArgumentException ignored) { /* Android's transformer has no external fetch enabled here. */ }
        var transformer = factory.newTransformer();
        transformer.setOutputProperty("encoding", "UTF-8");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); transformer.transform(new DOMSource(document), new StreamResult(bytes)); return bytes.toByteArray();
    }
    private static Element first(Element parent, String namespace, String name) {
        NodeList nodes = parent.getElementsByTagNameNS(namespace, name);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }
    private static Element child(Document document, Element parent, String namespace, String name) { Element result = document.createElementNS(namespace, name); parent.appendChild(result); return result; }
    private static MobiConversionException error(MobiConversionException.Reason reason, String message) { return new MobiConversionException(reason, message); }
}
