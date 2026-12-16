package airline;

import java.time.LocalDateTime;

public record Flight(String number, String from, String to, LocalDateTime departs, LocalDateTime arrives,
                     int rows, long fareCents, boolean cancelled) {

    public static final String LETTERS = "ABCDEF";

    public int seats() {
        return rows * LETTERS.length();
    }

    /** True for seats such as 12C that exist on this aircraft. */
    public boolean hasSeat(String seat) {
        return seat.matches("[1-9][0-9]?[A-F]") && Integer.parseInt(seat.substring(0, seat.length() - 1)) <= rows;
    }
}
