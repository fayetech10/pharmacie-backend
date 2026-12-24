package com.csu.pharmacie.cartes.service;

import java.io.OutputStream;
import java.util.function.Consumer;

/** Fichier écrit directement dans la réponse HTTP (ZIP de dossiers) ; {@code nom} sans extension. */
public record Telechargeable(String nom, Consumer<OutputStream> ecriture) {
}
