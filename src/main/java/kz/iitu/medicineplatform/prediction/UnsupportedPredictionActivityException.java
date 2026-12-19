package kz.iitu.medicineplatform.prediction;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class UnsupportedPredictionActivityException extends ResponseStatusException {
    public UnsupportedPredictionActivityException() {
        super(HttpStatus.BAD_REQUEST, "UNSUPPORTED_ACTIVITY: only the human AChE IC50 exploratory baseline is available");
    }
}
