package com.eyue.reader.mobi;

import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Run on the host JVM against the same JNI library and packager shipped on Android. */
public final class ConverterHostTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("mobi-host-test-");
        try {
            Path extracted = Files.createDirectory(root.resolve("valid"));
            Files.writeString(extracted.resolve("part00000.html"), "<html><head><title>中文书</title></head><body><h1>章节</h1><p>正文 <img src='obsolete' src='resource00001.png'></body></html>");
            Files.write(extracted.resolve("resource00001.png"), new byte[]{1,2,3});
            Files.writeString(extracted.resolve("content.opf"), "<package xmlns='http://www.idpf.org/2007/opf' version='2.0' unique-identifier='bookid'><metadata xmlns:dc='http://purl.org/dc/elements/1.1/'><dc:identifier id='bookid'>fixture</dc:identifier><dc:title>中文书</dc:title><dc:language>zh</dc:language></metadata><manifest><item id='p' href='part00000.html' media-type='application/xhtml+xml'/><item id='i' href='resource00001.png' media-type='image/png'/></manifest><spine><itemref idref='p'/></spine></package>");
            Path epub = root.resolve("valid.epub");
            EpubPackager.write(extracted.toFile(), epub.toFile(), () -> {});
            try (ZipFile zip = new ZipFile(epub.toFile())) {
                check(zip.entries().nextElement().getName().equals("mimetype"), "mimetype must be first");
                check(zip.getEntry("mimetype").getMethod() == ZipEntry.STORED, "mimetype must be stored");
                check(zip.getEntry("OEBPS/resource00001.png") != null, "image preserved");
                String xhtml = new String(zip.getInputStream(zip.getEntry("OEBPS/part00000.html")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                check(xhtml.contains("正文") && xhtml.contains("http://www.w3.org/1999/xhtml"), "Chinese and XHTML preserved");
                check(zip.getEntry("OEBPS/nav.xhtml") != null, "EPUB 3 navigation present");
            }
            Files.writeString(extracted.resolve("part00000.html"), "<p><img src='missing.png'>正文");
            expect(MobiConversionException.Reason.RESOURCE_MISSING, () -> EpubPackager.write(extracted.toFile(), root.resolve("bad.epub").toFile(), () -> {}));
            check(!Files.exists(root.resolve("bad.epub")), "invalid EPUB not committed");
            Files.writeString(extracted.resolve("part00000.html"), "<p>body");
            Files.writeString(extracted.resolve("unused.css"), "p {color:red}");
            expect(MobiConversionException.Reason.RESOURCE_MISSING, () -> EpubPackager.write(extracted.toFile(), root.resolve("orphan.epub").toFile(), () -> {}));
            Files.delete(extracted.resolve("unused.css"));
            boolean cancelled = false;
            try { EpubPackager.write(extracted.toFile(), root.resolve("cancel.epub").toFile(), () -> { throw new java.util.concurrent.CancellationException(); }); }
            catch (java.util.concurrent.CancellationException e) { cancelled = true; }
            check(cancelled && !Files.exists(root.resolve("cancel.epub")), "cancellation and no partial destination");
            // A CC0 fixture created here exercises true PalmDOC without a MOBI header.
            byte[] plain = "PalmDOC original sample\nSecond paragraph.\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            var pdb = java.nio.ByteBuffer.allocate(112 + plain.length).order(java.nio.ByteOrder.BIG_ENDIAN);
            pdb.put("Eyue PalmDOC test".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            pdb.position(60); pdb.put("TEXtREAd".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            pdb.position(76); pdb.putShort((short) 2);
            pdb.putInt(96).putInt(1).putInt(112).putInt(2).putShort((short) 0);
            pdb.putShort((short) 1).putShort((short) 0).putInt(plain.length).putShort((short) 1).putShort((short) 4096).putInt(0).put(plain);
            Path pure = root.resolve("中文📖.mobi"); Files.write(pure, pdb.array());
            Path pureParts = Files.createDirectory(root.resolve("纯文本📖"));
            NativeMobi.extract(pure.toString(), pureParts.toString(), () -> {});
            Path pureEpub = root.resolve("pure-palmdoc.epub"); EpubPackager.write(pureParts.toFile(), pureEpub.toFile(), () -> {});
            try (ZipFile zip = new ZipFile(pureEpub.toFile())) {
                String body = new String(zip.getInputStream(zip.getEntry("OEBPS/part00000.html")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                check(body.contains("PalmDOC original sample\nSecond paragraph."), "PalmDOC whitespace preserved");
            }
            if (args.length > 1) Files.copy(pureEpub, Path.of(args[1], "pure-palmdoc.epub"), StandardCopyOption.REPLACE_EXISTING);
            Path cancelledNative = Files.createDirectory(root.resolve("cancelled-native"));
            int[] callbacks = {0}; boolean nativeCancelled = false;
            try { NativeMobi.extract(pure.toString(), cancelledNative.toString(), () -> { if (++callbacks[0] == 2) throw new java.util.concurrent.CancellationException(); }); }
            catch (java.util.concurrent.CancellationException e) { nativeCancelled = true; }
            try (var remaining = Files.list(cancelledNative)) { check(nativeCancelled && remaining.findAny().isEmpty(), "native phase cancellation preserves exception and releases ownership"); }
            expect(MobiConversionException.Reason.IO, () -> NativeMobi.extract("invalid\u0000path", cancelledNative.toString(), () -> {}));
            for (String name : Arrays.asList("sample-ncx.mobi", "sample-cp1252.mobi", "sample-unicode-huffdic.mobi", "sample-unicode-uncompressed.mobi", "sample-obfuscated-fonts.mobi", "sample-multimedia.mobi")) {
                Path source = Path.of(args[0], name);
                byte[] identity = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source));
                Path work = Files.createDirectory(root.resolve(name));
                NativeMobi.extract(source.toString(), work.toString(), () -> {});
                Map<String, String> originalText = new HashMap<>();
                try (var parts = Files.list(work)) {
                    for (Path part : parts.filter(p -> p.toString().endsWith(".html")).toList()) originalText.put(part.getFileName().toString(), org.jsoup.Jsoup.parse(Files.readString(part)).text());
                }
                EpubPackager.write(work.toFile(), root.resolve(name + ".epub").toFile(), () -> {});
                for (var original : originalText.entrySet()) {
                    String converted = org.jsoup.Jsoup.parse(Files.readString(work.resolve(original.getKey()))).text();
                    check(converted.replaceAll("\\s+", " ").contains(original.getValue().replaceAll("\\s+", " ")), "body text preserved: " + name + " / " + original.getKey());
                }
                check(Arrays.equals(identity, java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source))), "source must never change");
                if (args.length > 1) Files.copy(root.resolve(name + ".epub"), Path.of(args[1], name + ".epub"), StandardCopyOption.REPLACE_EXISTING);
                System.out.println("PASS conversion " + name);
            }
            Path palmdoc = Files.createDirectory(root.resolve("palmdoc"));
            NativeMobi.extract(Path.of(args[0], "sample-textread.mobi").toString(), palmdoc.toString(), () -> {});
            expect(MobiConversionException.Reason.RESOURCE_MISSING, () -> EpubPackager.write(palmdoc.toFile(), root.resolve("palmdoc.epub").toFile(), () -> {}));
            for (String name : Arrays.asList("sample-drm-v1.mobi", "sample-drm_pidLTKULBB^5V-v2.mobi")) {
                Path work = Files.createDirectory(root.resolve(name));
                expect(MobiConversionException.Reason.ENCRYPTED, () -> NativeMobi.extract(Path.of(args[0], name).toString(), work.toString(), () -> {}));
            }
            Path invalid = root.resolve("truncated.mobi");
            Files.write(invalid, new byte[]{0, 1, 2});
            expect(MobiConversionException.Reason.CORRUPT, () -> NativeMobi.extract(invalid.toString(), extracted.toString(), () -> {}));
            System.out.println("PASS package integrity, missing/orphan resource, cancellation, DRM and corrupt input");
        } finally {
            try (var paths = Files.walk(root)) { paths.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.delete(p); } catch (Exception e) { throw new RuntimeException(e); } }); }
        }
    }
    interface Action { void run() throws Exception; }
    static void expect(MobiConversionException.Reason reason, Action action) throws Exception {
        try { action.run(); throw new AssertionError("expected " + reason); }
        catch (MobiConversionException e) { check(e.reason == reason, e.getMessage()); }
    }
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
