package com.example.roomie.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class OccupationsTest {

    private static List<String> list(String... codes) {
        return Arrays.asList(codes);
    }

    @Test
    public void normalizeRemovesDuplicatesAndUnknownAndSorts() {
        assertEquals(list("student", "family"), Occupations.normalize(list("family", "student", "family")));
        assertEquals(list("worker"), Occupations.normalize(list("abc", "worker", "any")));
        assertTrue(Occupations.normalize(null).isEmpty());
    }

    @Test
    public void legacyValueBecomesList() {
        assertTrue(Occupations.fromLegacy("any").isEmpty());
        assertTrue(Occupations.fromLegacy(null).isEmpty());
        assertEquals(list("student"), Occupations.fromLegacy("student"));
        assertEquals(list("worker"), Occupations.fromLegacy("worker"));
    }

    @Test
    public void legacyIsReadOnlyWhenListMissing() {
        // Backend chưa trả preferredOccupations
        assertEquals(list("student"), Occupations.fromApi(null, "student"));
        // Có trả, dù rỗng: rỗng = "Không yêu cầu", không đọc giá trị cũ
        assertTrue(Occupations.fromApi(Collections.emptyList(), "student").isEmpty());
        assertEquals(list("worker", "couple"), Occupations.fromApi(list("couple", "worker"), "any"));
    }

    @Test
    public void choosingNoPreferenceClearsOthers() {
        assertTrue(Occupations.applyChip(list("student", "worker"), null, true).isEmpty());
    }

    @Test
    public void choosingCodeAddsItInFixedOrder() {
        // Đang "Không yêu cầu" (rỗng) -> chọn Cặp đôi: "Không yêu cầu" tự bỏ
        assertEquals(list("couple"), Occupations.applyChip(list(), "couple", true));
        assertEquals(list("student", "elderly"), Occupations.applyChip(list("elderly"), "student", true));
    }

    @Test
    public void removingLastCodeFallsBackToNoPreference() {
        assertEquals(list("worker"), Occupations.applyChip(list("student", "worker"), "student", false));
        assertTrue(Occupations.applyChip(list("student"), "student", false).isEmpty());
    }

    @Test
    public void noPreferenceCannotBeUncheckedAlone() {
        assertTrue(Occupations.applyChip(list(), null, false).isEmpty());
    }
}
