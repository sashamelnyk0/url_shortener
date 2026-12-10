package com.sasha.urlshortener.link;

import com.sasha.urlshortener.link.service.CodeGenerator;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeGeneratorTest {

    private final CodeGenerator generator = new CodeGenerator(7);

    @Test
    void generatesCodeOfConfiguredLength() {
        assertThat(generator.generate()).hasSize(7);
    }

    @Test
    void usesOnlyBase62Characters() {
        for (int i = 0; i < 1_000; i++) {
            assertThat(generator.generate()).matches("^[a-zA-Z0-9]+$");
        }
    }

    @Test
    void generatesUniqueCodes() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            codes.add(generator.generate());
        }
        assertThat(codes).hasSize(10_000);
    }

    @Test
    void rejectsInvalidLength() {
        assertThatThrownBy(() -> new CodeGenerator(0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}