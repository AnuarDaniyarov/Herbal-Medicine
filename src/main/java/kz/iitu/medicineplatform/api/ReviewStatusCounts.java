package kz.iitu.medicineplatform.api;

/**
 * Total rows and how many of them carry a given review status.
 *
 * <p>Replaces an {@code Object[]} return type on the counting queries. Spring Data
 * wraps a single result row in an {@code Object[]}, so a method declared to return
 * {@code Object[]} handed back an array whose only element was the row array; reading
 * element zero as a {@link Number} threw ClassCastException and the admin dashboard
 * answered 500. An interface projection binds by alias and cannot be misread that way.
 */
public interface ReviewStatusCounts {
    long getTotal();

    long getMatching();
}
