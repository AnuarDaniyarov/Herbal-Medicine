package kz.iitu.medicineplatform.prediction;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class ModelNotLoadedException extends ResponseStatusException {
    public ModelNotLoadedException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_NOT_LOADED: " + message);
    }

    public ModelNotLoadedException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_NOT_LOADED: " + message, cause);
    }
}
