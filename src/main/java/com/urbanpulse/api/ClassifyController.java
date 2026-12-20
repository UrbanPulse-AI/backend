package com.urbanpulse.api;

import com.urbanpulse.classifier.CategoryResolver;
import com.urbanpulse.classifier.Prediction;
import com.urbanpulse.classifier.RoutingClassifier;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets the complaint form show a live category/department suggestion while the
 * citizen types, without creating a complaint.
 */
@RestController
@RequestMapping("/api/classify")
public class ClassifyController {

    private final CategoryResolver resolver;
    private final RoutingClassifier routingClassifier;

    public ClassifyController(CategoryResolver resolver, RoutingClassifier routingClassifier) {
        this.resolver = resolver;
        this.routingClassifier = routingClassifier;
    }

    /** Naive Bayes, then the LLM fallback when it is configured. Rate limited per client (see RateLimitInterceptor). */
    @PostMapping
    public ClassifyResponse classify(@Valid @RequestBody ClassifyRequest request) {
        CategoryResolver.Decision d = resolver.resolve(request.getDescription());
        Prediction p = d.prediction();
        return new ClassifyResponse(d.category(), p.confidence(), d.isDecided(),
                routingClassifier.routeToDepartment(d.category()), p.scores(), d.decidedBy());
    }
}
