package ukma.jpay.analysis.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.analysis.domain.AnalysisStatus;
import ukma.jpay.analysis.domain.ImageAnalysis;
import ukma.jpay.analysis.domain.PaymentDocumentAnalysis.DocumentType;
import ukma.jpay.analysis.error.AnalysisNotFoundException;
import ukma.jpay.analysis.error.InvalidUploadException;
import ukma.jpay.analysis.service.ImageAnalysisService;
import ukma.jpay.analysis.service.ImageUpload;

import java.io.IOException;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Documents: staff upload a photo or scan of a receipt, invoice or payment confirmation (from a buyer's dispute,
 * say), the model reads the total, date, merchant and card from it, and every upload stays in the history.
 * The page version of {@code /api/v1/analyses}.
 */
@Controller
@RequestMapping("/documents")
@PreAuthorize("hasRole('OPERATOR')")
public class DocumentPageController {

    static final int PAGE_SIZE = 20;

    private static final Map<DocumentType, String> TYPE_LABELS = new EnumMap<>(Map.of(
            DocumentType.RECEIPT, "Receipt",
            DocumentType.INVOICE, "Invoice",
            DocumentType.PAYMENT_CONFIRMATION, "Payment confirmation",
            DocumentType.BANK_STATEMENT, "Bank statement",
            DocumentType.OTHER, "Not a payment document",
            DocumentType.UNKNOWN, "Not read"));

    private final ImageAnalysisService analyses;
    private final DataSize maxFileSize;

    public DocumentPageController(ImageAnalysisService analyses,
                                  @Value("${jpay.analysis.max-file-size:5MB}") DataSize maxFileSize) {
        this.analyses = analyses;
        this.maxFileSize = maxFileSize;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "0") int page, Model model) {
        Page<ImageAnalysis> history = analyses.history(null, null, Math.max(page, 0), PAGE_SIZE);
        model.addAttribute("documents", history.getContent());
        model.addAttribute("history", history);
        model.addAttribute("typeLabels", TYPE_LABELS);
        model.addAttribute("maxBytes", maxFileSize.toBytes());
        model.addAttribute("maxSize", size(maxFileSize.toBytes()));
        model.addAttribute("modelConfigured", analyses.modelConfigured());
        return "documents/list";
    }

    @PostMapping
    public String upload(@RequestParam(name = "file", required = false) MultipartFile file,
                         Authentication authentication,
                         RedirectAttributes redirectAttributes) throws IOException {
        ImageAnalysis analysis;
        try {
            ImageUpload upload = file == null
                    ? ImageUpload.of(null, null, null, maxFileSize.toBytes())
                    : ImageUpload.of(file.getOriginalFilename(), file.getContentType(), file.getBytes(),
                    maxFileSize.toBytes());
            analysis = analyses.analyze(upload, authentication.getName());
        } catch (InvalidUploadException exception) {
            redirectAttributes.addFlashAttribute("error", explain(exception));
            return "redirect:/documents";
        }
        return "redirect:/documents/" + analysis.id();
    }

    @GetMapping("/{analysisId}")
    public String detail(@PathVariable UUID analysisId, Model model) {
        ImageAnalysis analysis;
        try {
            analysis = analyses.get(analysisId);
        } catch (AnalysisNotFoundException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        model.addAttribute("document", analysis);
        model.addAttribute("result", analysis.result());
        model.addAttribute("read", analysis.status() == AnalysisStatus.ANALYZED);
        model.addAttribute("typeLabel", TYPE_LABELS.get(analysis.result().documentType()));
        model.addAttribute("confidence", confidence(analysis.result().confidence()));
        model.addAttribute("fileSize", size(analysis.sizeBytes()));
        model.addAttribute("pageTitle", analysis.fileName());
        return "documents/detail";
    }

    /** The upload problem in words that say what to do next. */
    private String explain(InvalidUploadException exception) {
        return switch (exception.type()) {
            case EMPTY_FILE -> "Choose an image of the document first.";
            case FILE_TOO_LARGE -> "That file is over " + size(maxFileSize.toBytes())
                    + ". Crop the photo or take a smaller one.";
            default -> "That file isn't a JPEG, PNG, GIF or WebP image. For a PDF, upload a screenshot of the page.";
        };
    }

    /** 0.92 → "High, 92%": how sure the model is that it read the document right. */
    static String confidence(double value) {
        long percent = Math.round(Math.clamp(value, 0.0, 1.0) * 100);
        String level = value >= 0.8 ? "High" : value >= 0.5 ? "Medium" : "Low";
        return level + ", " + percent + "%";
    }

    /** 5242880 → "5 MB", 348160 → "340 KB", 900 → "900 bytes". */
    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " bytes";
        }
        if (bytes < 1024 * 1024) {
            return Math.round(bytes / 1024.0) + " KB";
        }
        double megabytes = bytes / (1024.0 * 1024.0);
        return megabytes == Math.floor(megabytes)
                ? (long) megabytes + " MB"
                : String.format(Locale.ROOT, "%.1f MB", megabytes);
    }
}
