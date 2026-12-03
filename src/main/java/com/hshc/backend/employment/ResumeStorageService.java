package com.hshc.backend.employment;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.io.ScratchFile;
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
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

@Service
public class ResumeStorageService {

    private static final Logger logger = LoggerFactory.getLogger(ResumeStorageService.class);
    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final long MAX_EXPANDED_DOCX_SIZE = 20L * 1024 * 1024;
    private static final long MAX_PDF_CACHE_SIZE = 32L * 1024 * 1024;
    private static final int MAX_DOCX_ENTRIES = 256;
    private static final int MAX_PDF_PAGES = 500;
    private static final Set<PosixFilePermission> PRIVATE_DIRECTORY_PERMISSIONS =
            PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> PRIVATE_FILE_PERMISSIONS =
            PosixFilePermissions.fromString("rw-------");
    private static final Set<String> ACTIVE_PDF_KEYS = Set.of(
            "AA", "AcroForm", "EmbeddedFile", "EmbeddedFiles", "GoToE", "GoToR",
            "ImportData", "JavaScript", "JS", "Launch", "OpenAction", "RichMedia",
            "SubmitForm", "XFA");
    private static final Set<String> ACTIVE_PDF_NAMES = Set.of(
            "JavaScript", "Launch", "RichMedia", "GoToE", "GoToR", "SubmitForm", "ImportData");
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
                || rawFilename.equals(".") || rawFilename.equals("..")
                || rawFilename.length() > 255
                || rawFilename.codePoints().anyMatch(Character::isISOControl)) {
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
        try (PDDocument document = Loader.loadPDF(content, null, null, null,
                () -> ScratchFile.getMainMemoryOnlyInstance(MAX_PDF_CACHE_SIZE))) {
            int pageCount = document.getNumberOfPages();
            if (document.isEncrypted() || pageCount < 1 || pageCount > MAX_PDF_PAGES) {
                throw invalidResume();
            }
            rejectActivePdfContent(document.getDocumentCatalog().getCOSObject());
        }
    }

    private void rejectActivePdfContent(COSBase value) {
        Set<COSBase> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<COSBase> pending = new ArrayDeque<>();
        pending.push(value);
        while (!pending.isEmpty()) {
            COSBase current = pending.pop();
            if (current == null || !visited.add(current)) continue;
            if (current instanceof COSObject object) {
                if (object.getObject() != null) pending.push(object.getObject());
            } else if (current instanceof COSDictionary dictionary) {
                for (COSName key : dictionary.keySet()) {
                    if (ACTIVE_PDF_KEYS.contains(key.getName())) throw invalidResume();
                    COSBase item = dictionary.getItem(key);
                    if (item != null) pending.push(item);
                }
            } else if (current instanceof COSArray array) {
                for (COSBase item : array) {
                    if (item != null) pending.push(item);
                }
            } else if (current instanceof COSName name && ACTIVE_PDF_NAMES.contains(name.getName())) {
                throw invalidResume();
            }
        }
    }

    private void validateDocx(byte[] content) throws Exception {
        Set<String> entryNames = new HashSet<>();
        long expandedSize = 0;
        ByteArrayOutputStream contentTypes = new ByteArrayOutputStream();
        ByteArrayOutputStream documentXml = new ByteArrayOutputStream();
        List<byte[]> relationshipFiles = new ArrayList<>();
        int entries = 0;
        Path archive;
        try {
            archive = createPrivateTempFile("hshc-docx-validation-", ".zip");
            Files.write(archive, content);
        } catch (IOException | UnsupportedOperationException ex) {
            logger.error("Resume validation staging failed ({})", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "We could not securely validate the resume. Please try again later.");
        }
        try {
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                Enumeration<? extends ZipEntry> zipEntries = zip.entries();
                while (zipEntries.hasMoreElements()) {
                    ZipEntry entry = zipEntries.nextElement();
                    if (++entries > MAX_DOCX_ENTRIES) throw invalidResume();
                    String name = entry.getName();
                    Path normalizedName = Path.of(name).normalize();
                    if (name.startsWith("/") || name.startsWith("\\") || normalizedName.startsWith("..")
                            || name.contains("\\") || name.codePoints().anyMatch(Character::isISOControl)
                            || !entryNames.add(name.toLowerCase(Locale.ROOT))) {
                        throw invalidResume();
                    }
                    if (entry.isDirectory()) continue;
                    if (containsActiveDocxContent(name)) {
                        throw invalidResume();
                    }
                    String lowerName = name.toLowerCase(Locale.ROOT);
                    ByteArrayOutputStream target = switch (name) {
                        case "[Content_Types].xml" -> contentTypes;
                        case "word/document.xml" -> documentXml;
                        default -> null;
                    };
                    boolean relationshipFile = lowerName.endsWith(".rels")
                            && (lowerName.startsWith("_rels/") || lowerName.contains("/_rels/"));
                    if (relationshipFile) {
                        target = new ByteArrayOutputStream();
                    }
                    byte[] buffer = new byte[8192];
                    int read;
                    long entrySize = 0;
                    try (var input = zip.getInputStream(entry)) {
                        while ((read = input.read(buffer)) != -1) {
                            entrySize += read;
                            expandedSize += read;
                            if (entrySize > MAX_EXPANDED_DOCX_SIZE || expandedSize > MAX_EXPANDED_DOCX_SIZE) {
                                throw invalidResume();
                            }
                            if (target != null) target.write(buffer, 0, read);
                        }
                    }
                    long expectedSize = entry.getSize();
                    if (expectedSize >= 0 && expectedSize != entrySize) throw invalidResume();
                    long compressedSize = entry.getCompressedSize();
                    if (entrySize > 100_000
                            && (compressedSize == 0 || (double) entrySize / compressedSize > 200.0)) {
                        throw invalidResume();
                    }
                    if (relationshipFile) relationshipFiles.add(target.toByteArray());
                }
            }
        } finally {
            try {
                Files.deleteIfExists(archive);
            } catch (IOException ex) {
                logger.error("Unable to remove temporary DOCX validation file ({})",
                        ex.getClass().getSimpleName());
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "We could not securely validate the resume. Please try again later.");
            }
        }
        if (contentTypes.size() == 0 || documentXml.size() == 0) throw invalidResume();
        parseXml(contentTypes.toByteArray());
        parseXml(documentXml.toByteArray());
        String types = new String(contentTypes.toByteArray(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        if (!types.contains("wordprocessingml.document.main+xml")
                || types.contains("macroenabled") || types.contains("vbaproject")
                || types.contains("activex") || types.contains("oleobject")) {
            throw invalidResume();
        }
        for (byte[] relationshipFile : relationshipFiles) {
            Document relationships = parseXml(relationshipFile);
            NodeList relationshipEntries = relationships.getElementsByTagName("*");
            for (int i = 0; i < relationshipEntries.getLength(); i++) {
                if (relationshipEntries.item(i) instanceof Element element
                        && ("external".equalsIgnoreCase(element.getAttribute("TargetMode"))
                        || isActiveRelationship(element.getAttribute("Type")))) {
                    throw invalidResume();
                }
            }
        }
    }

    private boolean containsActiveDocxContent(String name) {
        String lowerName = name.toLowerCase(Locale.ROOT);
        return lowerName.contains("/embeddings/") || lowerName.startsWith("embeddings/")
                || lowerName.contains("vbaproject") || lowerName.contains("/activex/")
                || lowerName.contains("customui") || lowerName.endsWith(".bin")
                || lowerName.endsWith(".exe") || lowerName.endsWith(".dll")
                || lowerName.endsWith(".com") || lowerName.endsWith(".bat")
                || lowerName.endsWith(".cmd") || lowerName.endsWith(".js")
                || lowerName.endsWith(".vbs") || lowerName.endsWith(".ps1")
                || lowerName.endsWith(".jar") || lowerName.endsWith(".class")
                || lowerName.endsWith(".lnk") || lowerName.endsWith(".svg");
    }

    private boolean isActiveRelationship(String type) {
        String lowerType = type.toLowerCase(Locale.ROOT);
        return lowerType.contains("oleobject") || lowerType.contains("vbaproject")
                || lowerType.contains("package") || lowerType.contains("control");
    }

    private Document parseXml(byte[] bytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setExpandEntityReferences(false);
        factory.setXIncludeAware(false);
        var builder = factory.newDocumentBuilder();
        builder.setErrorHandler(new DefaultHandler() {
            @Override
            public void error(SAXParseException exception) throws SAXException {
                throw exception;
            }

            @Override
            public void fatalError(SAXParseException exception) throws SAXException {
                throw exception;
            }
        });
        return builder.parse(new ByteArrayInputStream(bytes));
    }

    public StoredResume store(ValidatedResume resume) {
        String identifier = UUID.randomUUID().toString();
        Path temporary = null;
        Path destination = safePath(identifier + "." + resume.extension());
        try {
            ensurePrivateDirectory();
            temporary = Files.createTempFile(directory, "resume-", ".tmp",
                    PosixFilePermissions.asFileAttribute(PRIVATE_FILE_PERMISSIONS));
            Files.write(temporary, resume.content());
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, destination);
            }
            Files.setPosixFilePermissions(destination, PRIVATE_FILE_PERMISSIONS);
            return new StoredResume(identifier, resume.content().length);
        } catch (IOException | UnsupportedOperationException ex) {
            cleanup(temporary);
            cleanup(destination);
            logger.error("Resume storage failed ({})", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "We could not securely store the resume. Please try again later.");
        }
    }

    public Path getStoredPath(String identifier, String contentType) {
        if (identifier == null
                || !identifier.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        }
        String extension = "application/pdf".equals(contentType) ? "pdf"
                : "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(contentType) ? "docx" : null;
        if (extension == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        Path path = safePath(identifier + "." + extension);
        if (Files.isSymbolicLink(directory) || Files.isSymbolicLink(path)
                || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        }
        try {
            Files.setPosixFilePermissions(directory, PRIVATE_DIRECTORY_PERMISSIONS);
            Files.setPosixFilePermissions(path, PRIVATE_FILE_PERMISSIONS);
        } catch (IOException | UnsupportedOperationException ex) {
            logger.error("Resume permissions could not be secured ({})", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "The resume could not be securely accessed.");
        }
        return path;
    }

    public byte[] readStored(String identifier, String contentType) throws IOException {
        Path path = getStoredPath(identifier, contentType);
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] content = input.readNBytes((int) MAX_FILE_SIZE + 1);
            if (content.length > MAX_FILE_SIZE) {
                throw new IOException("Stored resume exceeds the configured size limit.");
            }
            return content;
        }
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
        if (Files.isSymbolicLink(directory)
                || !Files.isDirectory(path.getParent(), LinkOption.NOFOLLOW_LINKS)) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            logger.error("Unable to remove incomplete resume file ({})", ex.getClass().getSimpleName());
        }
    }

    private void ensurePrivateDirectory() throws IOException {
        Files.createDirectories(directory);
        if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Resume storage directory is not a private directory.");
        }
        Files.setPosixFilePermissions(directory, PRIVATE_DIRECTORY_PERMISSIONS);
    }

    private Path createPrivateTempFile(String prefix, String suffix) throws IOException {
        Path temporary = Files.createTempFile(prefix, suffix,
                PosixFilePermissions.asFileAttribute(PRIVATE_FILE_PERMISSIONS));
        if (Files.isSymbolicLink(temporary)) {
            Files.deleteIfExists(temporary);
            throw new IOException("Unable to create a private validation file.");
        }
        return temporary;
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
