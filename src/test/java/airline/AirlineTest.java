package airline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class AirlineTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2030, 6, 1, 12, 0);
    private static final LocalDateTime DEPARTS = NOW.plusDays(10);

    @TempDir
    Path folder;
    private Path file;
    private Journal journal;
    private Airline airline;

    @BeforeEach
    void setUp() {
        file = folder.resolve("test.journal");
        openAt(NOW);
        airline.scheduleFlight("sk101", "cai", "DXB", DEPARTS, DEPARTS.plusHours(3), 2, 60050);
        airline.register("Mona");
        airline.register("Omar");
    }

    @AfterEach
    void close() {
        journal.close();
    }

    private void openAt(LocalDateTime now) {
        if (journal != null) {
            journal.close();
        }
        journal = new Journal(file);
        airline = new Airline(journal, Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }

    private static void rejected(String part, Executable action) {
        String message = assertThrows(BookingException.class, action).getMessage();
        assertTrue(message.contains(part), message);
    }

    private int points(String id) {
        return airline.passenger(id).points();
    }

    @Test
    void everythingSurvivesARestart() {
        Ticket kept = airline.book("P1001", "SK101", "1a", false);
        airline.changeSeat(kept.code(), "2F");
        airline.cancelTicket(airline.book("P1002", "SK101", "1B", false).code());
        airline.rescheduleFlight("SK101", DEPARTS.plusDays(1), DEPARTS.plusDays(2));
        Object before = List.of(airline.search("", "", null), airline.ticketsOf("P1001"), airline.ticketsOf("P1002"),
                airline.passenger("P1001"), airline.passenger("P1002"), airline.seatMap("SK101"));
        openAt(NOW);
        assertEquals(before, List.of(airline.search("", "", null), airline.ticketsOf("P1001"), airline.ticketsOf("P1002"),
                airline.passenger("P1001"), airline.passenger("P1002"), airline.seatMap("SK101")));
        assertEquals("T00003", airline.book("P1002", "SK101", "1A", false).code());
    }

    @Test
    void aSeatIsSoldOnce() {
        airline.book("P1001", "SK101", "1A", false);
        rejected("taken", () -> airline.book("P1002", "SK101", "1a", false));
        rejected("already on this flight", () -> airline.book("P1001", "SK101", "1B", false));
        for (String seat : List.of("0A", "3A", "1G", "A1", "", "01A")) {
            rejected("Seats on this flight", () -> airline.book("P1002", "SK101", seat, false));
        }
        assertEquals(List.of(" 1  X B C  D E F", " 2  A B C  D E F"), airline.seatMap("SK101"));
        assertEquals(11, airline.seatsLeft(airline.flight("SK101")));
    }

    @Test
    void cancellingFreesTheSeatAndReversesPoints() {
        Ticket t = airline.book("P1001", "SK101", "1A", false);
        assertEquals(600, points("P1001"));
        assertEquals(60050, airline.cancelTicket(t.code()));
        assertEquals(0, points("P1001"));
        rejected("no active ticket", () -> airline.cancelTicket(t.code()));
        airline.book("P1002", "SK101", "1A", false);
    }

    @Test
    void refundDependsOnNotice() {
        String code = airline.book("P1001", "SK101", "1A", false).code();
        openAt(DEPARTS.minusHours(24));
        assertEquals(60050, airline.refundFor(code));
        openAt(DEPARTS.minusHours(24).plusMinutes(1));
        assertEquals(30025, airline.refundFor(code));
        openAt(DEPARTS);
        rejected("departed", () -> airline.cancelTicket(code));
    }

    @Test
    void aRewardCosts500PointsAndHalvesThePrice() {
        airline.scheduleFlight("SK102", "DXB", "CAI", DEPARTS.plusDays(3), DEPARTS.plusDays(4), 2, 10001);
        rejected("needs 500 points", () -> airline.book("P1001", "SK102", "1A", true));
        airline.book("P1001", "SK101", "1A", false);
        Ticket reward = airline.book("P1001", "SK102", "1A", true);
        assertEquals(5001, reward.paidCents());
        assertEquals(600 - 500 + 50, points("P1001"));
        airline.cancelTicket(reward.code());
        assertEquals(600, points("P1001"));
    }

    @Test
    void cancellingAFlightRefundsEveryone() {
        airline.book("P1001", "SK101", "1A", false);
        airline.book("P1002", "SK101", "1B", false);
        assertEquals(2, airline.cancelFlight("SK101").size());
        assertTrue(airline.ticketsOf("P1001").get(0).cancelled());
        assertEquals(0, points("P1002"));
        assertTrue(airline.search("", "", null).isEmpty());
        rejected("was cancelled", () -> airline.book("P1001", "SK101", "1A", false));
        openAt(NOW);
        assertEquals(0, points("P1002"));
    }

    @Test
    void searchFiltersByRouteAndDate() {
        assertEquals(1, airline.search("cai", "dxb", DEPARTS.toLocalDate()).size());
        assertEquals(0, airline.search("dxb", "", null).size());
        assertEquals(0, airline.search("", "", NOW.toLocalDate()).size());
    }

    @Test
    void flightsAreValidated() {
        rejected("already exists", () -> airline.scheduleFlight("SK101", "CAI", "DXB", DEPARTS, DEPARTS.plusHours(1), 2, 1));
        rejected("look like", () -> airline.scheduleFlight("101", "CAI", "DXB", DEPARTS, DEPARTS.plusHours(1), 2, 1));
        rejected("differ", () -> airline.scheduleFlight("SK9", "CAI", "cai", DEPARTS, DEPARTS.plusHours(1), 2, 1));
        rejected("arrives before", () -> airline.scheduleFlight("SK9", "CAI", "DXB", DEPARTS, DEPARTS, 2, 1));
        rejected("future", () -> airline.rescheduleFlight("SK101", NOW, DEPARTS));
        rejected("name", () -> airline.register("a\tb"));
    }

    @Test
    void aHalfWrittenLastEventIsDropped() throws IOException {
        airline.book("P1001", "SK101", "1A", false);
        journal.close();
        Files.writeString(file, "1234abcd\tbooked\tT000", StandardOpenOption.APPEND);
        openAt(NOW);
        assertEquals(1, airline.ticketsOf("P1001").size());
        airline.book("P1002", "SK101", "1B", false);
        openAt(NOW);
        assertEquals(1, airline.ticketsOf("P1002").size());
    }

    @Test
    void damageInTheMiddleIsReported() throws IOException {
        journal.close();
        Files.writeString(file, Files.readString(file).replace("Mona", "Nona"));
        journal = new Journal(file);
        String message = assertThrows(IllegalStateException.class, () -> new Airline(journal, Clock.systemUTC())).getMessage();
        assertTrue(message.contains("line 2"), message);
    }

    @Test
    void aSecondCopyCannotOpenTheSameJournal() {
        rejected("Another copy", () -> new Journal(file));
    }

    @Test
    void theConsoleHandlesAWholeVisitAndBadInput() {
        String input = String.join("\n", "9", "x", "3", "P1001", "SK101", "1A", "y", "6", "T00001", "n",
                "7", "1", "SK7", "CAI", "JED", "soon", "0", "4", "P1001", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new Main(airline, new BufferedReader(new StringReader(input)), new PrintStream(out)).run();
        String text = out.toString();
        assertTrue(text.contains("Choose a number from 0 to 7."));
        assertTrue(text.contains("Booked T00001, seat 1A. Points: 600"));
        assertTrue(text.contains("! Enter a time such as"));
        assertTrue(text.contains("Mona, 600 points"));
        assertTrue(text.endsWith("Goodbye." + System.lineSeparator()));
    }
}
