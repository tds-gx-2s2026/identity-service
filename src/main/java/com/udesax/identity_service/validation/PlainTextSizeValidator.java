package com.udesax.identity_service.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.web.util.HtmlUtils;

public class PlainTextSizeValidator implements ConstraintValidator<PlainTextSize, String> {

    private int max;

    @Override
    public void initialize(PlainTextSize constraint) {
        max = constraint.max();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || HtmlUtils.htmlUnescape(value).length() <= max;
    }
}
