package com.wisekoin.backend.module.auth.dto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RegisterRequestValidationTest {
    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    void strongPasswordIsAccepted() {
        assertTrue(passwordViolations("Wise#Koin2026").isEmpty());
    }

    @Test
    void weakPasswordsAreRejected() {
        assertFalse(passwordViolations("123").isEmpty());
        assertFalse(passwordViolations("testpass123").isEmpty());
        assertFalse(passwordViolations("NoSymbol123").isEmpty());
        assertFalse(passwordViolations("Aa1!" + "x".repeat(125)).isEmpty());
    }

    private Set<ConstraintViolation<RegisterRequest>> passwordViolations(String password) {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("user");
        request.setEmail("user@wisekoin.com");
        request.setPassword(password);
        return validator.validateProperty(request, "password");
    }
}
