package com.soa.registre.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Règle de comparaison des noms utilisée par VerifierIdentite. */
class NormalisationNomTest {

    @Test
    void casseAccentsEspacesEtTiretsIgnores() {
        assertThat(RegistreService.normaliser("  BEN-SALAH ")).isEqualTo(RegistreService.normaliser("Ben Salah"));
        assertThat(RegistreService.normaliser("Inès")).isEqualTo(RegistreService.normaliser("ines"));
        assertThat(RegistreService.normaliser("Ben  Salah")).isEqualTo("ben salah");
        assertThat(RegistreService.normaliser("D'Amico")).isEqualTo(RegistreService.normaliser("d amico"));
    }

    @Test
    void nomsDifferentsRestentDifferents() {
        assertThat(RegistreService.normaliser("Ben Salah")).isNotEqualTo(RegistreService.normaliser("Ben Saleh"));
        assertThat(RegistreService.normaliser(null)).isEmpty();
    }
}
