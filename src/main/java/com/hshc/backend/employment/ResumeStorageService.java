package com.hshc.backend.employment;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
public class ResumeStorageService {

    private static final Logger logger = LoggerFactory.getLogger(ResumeStorageService.class);
    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final long MAX_EXPANDED_DOCX_SIZE = 20L * 1024 * 1024;
    private static final int MAX_DOCX_ENTRIES = 256;
    private final Path directory;

    public ResumeStorageService(@Value("${app.employment.resume-directory:data/resumes}") String directory) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    public ValidatedResume validate(MultipartFile file) {
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Resume files must be 5 MB or smaller.");
        }
        String rawFilename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (rawFilename.isBlank() || rawFilename.contains("/") || rawFilename.contains("\\")
                || rawFilename.equals(".") || rawFilename.equals("..")) {
            throw invalidResume();
        }
        String originalFilename = StringUtils.cleanPath(rawFilename);
        String lowerName = originalFilename.toLowerCase(Locale.ROOT);
        String extension = lowerName.endsWith(".pdf") ? "pdf" : lowerName.endsWith(".docx") ? "docx" : null;
        if (extension == null) throw invalidResume();

        try {
            byte[] content = file.getBytes();
            if (content.length == 0 || content.length > MAX_FILE_SIZE) {
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Resume files must be 5 MB or smaller.");
            }
            String contentType;
            if ("pdf".equals(extension)) {
                validatePdf(content);
                contentType = "application/pdf";
            } else {
                validateDocx(content);
                contentType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            }
            return new ValidatedResume(originalFilename, contentType, content, extension);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw invalidResume();
        }
    }

    private void validatePdf(byte[] content) throws IOException {
        if (content.length < 10 || !startsWith(content, "%PDF-")
                || !containsTail(content, "%%EOF", 2048)) {
            throw invalidResume();
        }
        try (PDDocument document = Loader.loadPDF(content)) {
            if (document.isEncrypted() || document.getNumberOfPages() < 1) throw invalidResume();
            rejectActivePdfContent(document.getDocumentCatalog().getCOSObject(),
                    Collections.newSetFromMap(new IdentityHashMap<>()));
        }
    }

    private void rejectActivePdfContent(COSBase value, Set<COSBase> visited) {
        if (value == null || !visited.add(value)) return;
        if (value instanceof COSObject object) {
            rejectActivePdfContent(object.getObject(), visited);
        } else if (value instanceof COSDictionary dictionary) {
            for (COSName key : dictionary.keySet()) {
                if (Set.of("AA", "AcroForm", "EmbeddedFile", "EmbeddedFiles", "GoToE", "GoToR",
                        "ImportData", "JavaScript", "JS", "Launch", "OpenAction", "RichMedia",
                        "SubmitForm", "XFA").contains(key.getName())) {
                    throw invalidResume();
                }
                rejectActivePdfContent(dictionary.getItem(key), visited);
            }
        } else if (value instanceof COSArray array) {
            for (COSBase item : array) rejectActivePdfContent(item, visited);
        } else if (value instanceof COSName name
                && Set.of("JavaScript", "Launch", "RichMedia", "GoToE", "GoToR", "SubmitForm", "ImportData")
                        .contains(name.getName())) {
            throw invalidResume();
        }
    }

    private void validateDocx(byte[] content) throws Exception {
        Set<String> entryNames = new HashSet<>();
        long expandedSize = 0;
        boolean contentTypesFound = false;
        boolean documentFound = false;
        ByteArrayOutputStream contentTypes = new ByteArrayOutputStream();
        ByteArrayOutputStream documentXml = new ByteArrayOutputStream();
        ByteArrayOutputStream documentRelationships = new ByteArrayOutputStream();
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_DOCX_ENTRIES) throw invalidResume();
                String name = entry.getName();
                Path normalizedName = Path.of(name).normalize();
                if (name.startsWith("/") || name.startsWith("\\") || normalizedName.startsWith("..")
                        || name.contains("\\") || !entryNames.add(name)) {
                    throw invalidResume();
                }
                if (entry.isDirectory()) continue;
                if (name.startsWith("word/embeddings/") || name.equals("word/vbaProject.bin")
                        || name.toLowerCase(Locale.ROOT).contains("vbaproject")) {
                    throw invalidResume();
                }
                ByteArrayOutputStream target = switch (name) {
                    case "[Content_Types].xml" -> contentTypes;
                    case "word/document.xml" -> documentXml;
                    case "word/_rels/document.xml.rels" -> documentRelationships;
                    default -> null;
                };
                byte[] buffer = new byte[8192];
                int read;
                long entrySize = 0;
                while ((read = zip.read(buffer)) != -1) {
                    entrySize += read;
                    expandedSize += read;
                    if (entrySize > MAX_EXPANDED_DOCX_SIZE || expandedSize > MAX_EXPANDED_DOCX_SIZE) {
                        throw invalidResume();
                    }
                    if (target != null) target.write(buffer, 0, read);
                }
                long compressedSize = entry.getCompressedSize();
                if (compressedSize > 0 && entrySize > 100_000 && entrySize / compressedSize > 200) {
                    throw invalidResume();
                }
            }
        }
        contentTypesFound = contentTypes.size() > 0;
        documentFound = documentXml.size() > 0;
        if (!contentTypesFound || !documentFound) throw invalidResume();
        Document typesDocument = parseXml(contentTypes.toByteArray());
        parseXml(documentXml.toByteArray());
        String types = new String(contentTypes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8)
                .toLowerCase(Locale.ROOT);
        if (!types.contains("wordprocessingml.document.main+xml")) throw invalidResume();
        if (documentRelationships.size() > 0) {
            Document relationships = parseXml(documentRelationships.toByteArray());
            NodeList relationshipEntries = relationships.getElementsByTagName("*");
            for (int i = 0; i < relationshipEntries.getLength(); i++) {
                if (relationshipEntries.item(i) instanceof Element element
                        && ("external".equalsIgnoreCase(element.getAttribute("TargetMode"))
                        || element.getAttribute("Type").toLowerCase(Locale.ROOT).contains("oleobject"))) {
                    throw invalidResume();
                }
            }
        }
    }

    private Document parseXml(byte[] bytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    public StoredResume store(ValidatedResume resume) {
        String identifier = UUID.randomUUID().toString();
        Path temporary = null;
        Path destination = safePath(identifier + "." + resume.extension());
        try {
            Files.createDirectories(directory);
            temporary = Files.createTempFile(directory, "resume-", ".tmp");
            Files.write(temporary, resume.content());
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, destination);
            }
            return new StoredResume(identifier, resume.content().length);
        } catch (IOException ex) {
            cleanup(temporary);
            cleanup(destination);
            logger.error("Resume storage failed ({})", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "We could not securely store the resume. Please try again later.");
        }
    }

    public Path getStoredPath(String identifier, String contentType) {
        if (identifier == null || !identifier.matches("[0-9a-fA-F-]{36}")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        }
        String extension = "application/pdf".equals(contentType) ? "pdf"
                : "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(contentType) ? "docx" : null;
        if (extension == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        Path path = safePath(identifier + "." + extension);
        if (!Files.isRegularFile(path)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        return path;
    }

    public void deleteStored(String identifier) {
        if (identifier == null || !identifier.matches("[0-9a-fA-F-]{36}")) return;
        cleanup(safePath(identifier + ".pdf"));
        cleanup(safePath(identifier + ".docx"));
    }

    private Path safePath(String filename) {
        Path path = directory.resolve(filename).normalize();
        if (!path.getParent().equals(directory)) throw invalidResume();
        return path;
    }

    private void cleanup(Path path) {
        if (path == null) return;
        if (!Files.isDirectory(path.getParent())) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            logger.error("Unable to remove incomplete resume file ({})", ex.getClass().getSimpleName());
        }
    }

    private boolean startsWith(byte[] bytes, String prefix) {
        return new String(bytes, 0, Math.min(bytes.length, prefix.length()), java.nio.charset.StandardCharsets.US_ASCII)
                .equals(prefix);
    }

    private boolean containsTail(byte[] bytes, String value, int tailSize) {
        int start = Math.max(0, bytes.length - tailSize);
        String tail = new String(bytes, start, bytes.length - start, java.nio.charset.StandardCharsets.US_ASCII);
        return tail.contains(value);
    }

    private ResponseStatusException invalidResume() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Upload a valid PDF or DOCX resume that is 5 MB or smaller.");
    }

    public record ValidatedResume(String originalFilename, String contentType, byte[] content, String extension) {
        public long size() { return content.length; }
    }

    public record StoredResume(String identifier, long size) {
    }
}
