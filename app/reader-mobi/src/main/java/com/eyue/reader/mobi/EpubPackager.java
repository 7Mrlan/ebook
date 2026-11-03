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
        for (Path path : html) {
            checkActive.run();
            // Old MOBI contains HTML rather than XML. jsoup closes legacy tags without flattening
            // the text, headings, embedded images, inline styles, or libmobi's rewritten links.
            String originalHtml = readUtf8(path);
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
                    String property = element.tagName().equals("p") ? dimension.equals("width") ? "text-indent" : "margin-top" : dimension;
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
        Pattern attribute = Pattern.compile("([^\\s=/'\">]+)(\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+))?");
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
            while (matcher.find()) values.put(matcher.group(1).toLowerCase(Locale.ROOT), matcher.group(2) == null ? "" : matcher.group(2));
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
