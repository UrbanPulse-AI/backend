package com.urbanpulse.api;

import com.urbanpulse.classifier.CategoryClassifier;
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

    private final CategoryClassifier categoryClassifier;
    private final RoutingClassifier routingClassifier;

    public ClassifyController(CategoryClassifier categoryClassifier, RoutingClassifier routingClassifier) {
        this.categoryClassifier = categoryClassifier;
        this.routingClassifier = routingClassifier;
    }

    @PostMapping
    public ClassifyResponse classify(@Valid @RequestBody ClassifyRequest request) {
        Prediction p = categoryClassifier.predict(request.getDescription());
        return new ClassifyResponse(p.category(), p.confidence(), p.isConfident(),
                routingClassifier.routeToDepartment(p.category()), p.scores());
    }
}
