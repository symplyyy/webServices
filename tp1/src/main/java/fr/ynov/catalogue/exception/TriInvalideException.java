package fr.ynov.catalogue.exception;

import java.util.Set;

public class TriInvalideException extends RuntimeException {

    public TriInvalideException(String champ, Set<String> autorises) {
        super("Tri impossible sur '" + champ + "'. Champs autorises : " + String.join(", ", autorises));
    }
}
