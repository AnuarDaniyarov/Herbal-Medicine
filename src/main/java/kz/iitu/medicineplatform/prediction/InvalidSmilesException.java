package kz.iitu.medicineplatform.prediction;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The submitted SMILES is not a chemical structure. Surfaced as 400 with code
 * {@code INVALID_SMILES} (spec item C2), replacing the old message that admitted
 * it had only checked the string format.
 */
@ResponseStatus(HttpStatus.BAD_REQUEST)
public class InvalidSmilesException extends RuntimeException {
    public InvalidSmilesException(String message) {
        super(message);
    }
}
