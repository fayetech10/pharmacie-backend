package com.csu.pharmacie.cartes.config;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** Messages propres aux cartes ; le reste est traité par le {@code GestionnaireErreurs} du socle. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ErreursCartes {

    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Map<String, Object>> conflit(Exception e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "status", HttpStatus.CONFLICT.value(),
                "code", "CONFLIT_VERSION",
                "message", "Ces données viennent d'être modifiées par quelqu'un d'autre. Rien n'a été enregistré : actualisez puis recommencez."));
    }
}
