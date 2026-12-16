package airline;

/** A rule was broken. The message is written for the person at the keyboard. */
public class BookingException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public BookingException(String message) {
        super(message);
    }
}
