package ukma.jpay.analysis.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ukma.jpay.analysis.domain.AnalysisStatus;
import ukma.jpay.analysis.domain.ImageAnalysis;
import ukma.jpay.analysis.service.ImageAnalysisService;
import ukma.jpay.analysis.service.ImageUpload;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/analyses")
@Tag(name = "AI analyses", description = "Images of payment documents read by the model, and their history")
public class ImageAnalysisController {

    private final ImageAnalysisService analyses;
    private final DataSize maxFileSize;

    public ImageAnalysisController(ImageAnalysisService analyses,
                                   @Value("${jpay.analysis.max-file-size:5MB}") DataSize maxFileSize) {
        this.analyses = analyses;
        this.maxFileSize = maxFileSize;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload an image of a payment document and analyse it",
            description = "JPEG, PNG, GIF or WebP up to the configured size. The result is stored in the history; "
                    + "when the model fails, a fallback result is stored and returned with status FALLBACK.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Stored: status ANALYZED, or FALLBACK if the model failed"),
            @ApiResponse(responseCode = "400", description = "No file, or an empty one",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Only operators and administrators upload",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "413", description = "Larger than jpay.analysis.max-file-size",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "Not a JPEG, PNG, GIF or WebP image",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<AnalysisResponse> upload(@RequestPart("file") MultipartFile file,
                                                   Authentication authentication) throws IOException {
        ImageUpload upload = ImageUpload.of(file.getOriginalFilename(), file.getContentType(), file.getBytes(),
                maxFileSize.toBytes());
        ImageAnalysis analysis = analyses.analyze(upload, authentication.getName());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{analysisId}")
                .buildAndExpand(analysis.id())
                .toUri();
        return ResponseEntity.created(location).body(AnalysisResponse.from(analysis));
    }

    @GetMapping
    @Operation(summary = "History of analyses, newest first")
    public PageResponse<AnalysisResponse> history(
            @Parameter(description = "Only analyses with this status")
            @RequestParam(required = false) AnalysisStatus status,
            @Parameter(description = "Only analyses of this content type, for example image/png")
            @RequestParam(required = false) String contentType,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.from(analyses.history(status, contentType, page, size), AnalysisResponse::from);
    }

    @GetMapping("/{analysisId}")
    @Operation(summary = "One analysis")
    public AnalysisResponse get(@PathVariable UUID analysisId) {
        return AnalysisResponse.from(analyses.get(analysisId));
    }
}
