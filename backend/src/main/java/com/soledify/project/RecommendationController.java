package com.soledify.project;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/projects/{projectId}/bom/{lineId}/recommendations")
@Tag(name = "Specification-based product recommendations")
@SecurityRequirement(name = "warehouseBearer")
public class RecommendationController {
    record Request(@Positive long candidateVariantId) {}
    enum Outcome { APPROVE, REJECT }
    record Decision(@NotNull Outcome outcome, @NotBlank @Size(max=500) String note) {}

    private final ProjectController projects;
    private final BomController bom;
    private final ProductRecommendations recommendations;

    RecommendationController(ProjectController projects, BomController bom, ProductRecommendations recommendations) {
        this.projects = projects;
        this.bom = bom;
        this.recommendations = recommendations;
    }

    @GetMapping
    @Transactional(readOnly=true)
    ProductRecommendations.Result list(JwtAuthenticationToken auth, @PathVariable @Positive long projectId,
            @PathVariable @Positive long lineId) {
        requireRead(auth);
        var project = projects.requireProject(auth,projectId,false);
        return recommendations.recommend(auth,bom.find(projectId,lineId),open(project) && has(auth,"project.manage"),
                has(auth,"recommendations.approve"));
    }

    @GetMapping("/reviews")
    @Transactional(readOnly=true)
    ProjectController.Page<ProductRecommendations.Review> reviews(JwtAuthenticationToken auth,
            @PathVariable @Positive long projectId,@PathVariable @Positive long lineId,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        requireRead(auth);
        projects.requireProject(auth,projectId,false);
        bom.find(projectId,lineId);
        return recommendations.reviews(projectId,lineId,page,size);
    }

    @PostMapping("/reviews")
    @Transactional
    ProductRecommendations.Review request(JwtAuthenticationToken auth,@PathVariable @Positive long projectId,
            @PathVariable @Positive long lineId,@Valid @RequestBody Request request) {
        requireRead(auth);
        if (!has(auth,"project.manage")) throw forbidden("Project management permission is required to request a review.");
        var project = projects.requireProject(auth,projectId,true);
        if (!open(project)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Only open projects can request substitutions.");
        return recommendations.request(projectId,bom.find(projectId,lineId),request.candidateVariantId(),auth.getName());
    }

    @PostMapping("/reviews/{reviewId}/decision")
    @Transactional
    ProductRecommendations.Review decide(JwtAuthenticationToken auth,@PathVariable @Positive long projectId,
            @PathVariable @Positive long lineId,@PathVariable @Positive long reviewId,@Valid @RequestBody Decision decision) {
        if (!has(auth,"recommendations.approve")) throw forbidden("Engineering review permission is required.");
        var project = projects.requireProject(auth,projectId,true);
        if (decision.outcome() == Outcome.APPROVE && !open(project)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Approvals require an open project.");
        }
        return recommendations.decide(projectId,bom.find(projectId,lineId),reviewId,
                decision.outcome() == Outcome.APPROVE,decision.note().strip(),auth.getName());
    }

    private static boolean open(ProjectController.Project project) {
        return project.status() != ProjectController.Status.CANCELLED && project.status() != ProjectController.Status.COMPLETED;
    }

    private static void requireRead(JwtAuthenticationToken auth) {
        if (!has(auth,"recommendations.read") && !has(auth,"recommendations.approve"))
            throw forbidden("Recommendation viewing permission is required.");
    }

    private static boolean has(JwtAuthenticationToken auth, String permission) {
        return auth.getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals(permission));
    }

    private static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN,message);
    }
}
