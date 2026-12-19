package kz.iitu.medicineplatform.chem;

/**
 * The supplied SMILES is not a chemical structure CDK can parse and standardize.
 *
 * <p>Distinct from CDK's own {@code org.openscience.cdk.exception.InvalidSmilesException},
 * which this wraps. The API surfaces it as 400 with code {@code INVALID_SMILES}:
 * the previous hand-rolled bracket counter admitted strings that are not molecules,
 * and said so in its own error message.
 */
public class SmilesStructureException extends RuntimeException {
    public SmilesStructureException(String message) {
        super(message);
    }

    public SmilesStructureException(String message, Throwable cause) {
        super(message, cause);
    }
}
