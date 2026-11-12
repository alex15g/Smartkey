package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.smartkey.device.web.SlotRequest;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

class SlotRequestValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    void slotNumberMustBePositive() {
        assertThat(validator.validate(new SlotRequest(0, UUID.randomUUID()))).isNotEmpty();
        assertThat(validator.validate(new SlotRequest(-1, UUID.randomUUID()))).isNotEmpty();
    }

    @Test
    void positiveSlotNumberHasNoArbitraryUpperBound() {
        assertThat(validator.validate(new SlotRequest(65, UUID.randomUUID()))).isEmpty();
    }
}
