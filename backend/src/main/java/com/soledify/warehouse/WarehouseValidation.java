package com.soledify.warehouse;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {WarehouseController.class, TransferController.class, com.soledify.project.ProjectController.class, com.soledify.project.BomController.class, com.soledify.project.ReservationController.class, com.soledify.project.DispatchController.class, com.soledify.project.RecommendationController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
class WarehouseValidation {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalidBody(MethodArgumentNotValidException error) {
        Map<String, String> fields = new LinkedHashMap<>();
        error.getBindingResult().getFieldErrors()
                .forEach(field -> fields.putIfAbsent(field.getField(), field.getDefaultMessage()));
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Check the highlighted fields.");
        problem.setProperty("errors", fields);
        return problem;
    }
}
