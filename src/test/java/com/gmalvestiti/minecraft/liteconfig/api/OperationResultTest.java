package com.gmalvestiti.minecraft.liteconfig.api;

import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OperationResultTest {

    @Test
    void testReportsAnAcceptedResultWithoutViolations() {
        OperationResult accepted = new OperationResult.Accepted();

        assertTrue(accepted.accepted());
        assertTrue(accepted.violations().isEmpty());
        assertEquals(new OperationResult.Accepted(), accepted);
    }

    @Test
    void testReportsARejectedResultWithItsViolations() {
        OperationResult rejected = new OperationResult.Rejected(List.of(Violation.of("rule", "broken")));

        assertFalse(rejected.accepted());
        assertEquals(List.of("rule"), rejected.violations().stream().map(Violation::id).toList());
    }

    @Test
    void testCopiesAndFreezesTheViolationsItReceives() {
        List<Violation> mutable = new ArrayList<>();
        mutable.add(Violation.of("rule", "broken"));

        OperationResult rejected = new OperationResult.Rejected(mutable);
        mutable.clear();

        assertEquals(1, rejected.violations().size(), "the result must not alias the caller's list");
        List<Violation> violations = rejected.violations();
        assertThrows(UnsupportedOperationException.class, violations::clear);
    }

    @Test
    void testRejectsMissingViolations() {
        assertThrows(NullPointerException.class, () -> new OperationResult.Rejected(null));
    }

    @Test
    void testRejectsAnEmptyViolationList() {
        assertThrows(IllegalArgumentException.class, () -> new OperationResult.Rejected(List.of()));
    }
}