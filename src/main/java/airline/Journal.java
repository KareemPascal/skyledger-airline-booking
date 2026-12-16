package airline;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/**
 * An append-only file of events. Each line is "checksum TAB event".
 *
 * <p>A crash can leave a half-written last line. It was never confirmed to
 * the user, so it is dropped on the next start. Damage anywhere else is
 * reported, because skipping an event would silently change bookings.
 */
public final class Journal implements AutoCloseable {

    private final FileChannel file;

    public Journal(Path path) {
        try {
            file = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
            if (tryLock(file) == null) {
                file.close();
                throw new BookingException("Another copy of the program is using " + path.getFileName() + ".");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static FileLock tryLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock();
        } catch (java.nio.channels.OverlappingFileLockException e) {
            return null;
        }
    }

    public List<Event> load() {
        try {
            ByteBuffer bytes = ByteBuffer.allocate(Math.toIntExact(file.size()));
            file.position(0);
            while (bytes.hasRemaining() && file.read(bytes) >= 0) {
                // keep reading
            }
            byte[] content = bytes.array();
            List<Event> events = new ArrayList<>();
            int start = 0;
            for (int i = 0; i < content.length; i++) {
                if (content[i] == '\n') {
                    events.add(parse(new String(content, start, i - start, StandardCharsets.UTF_8), events.size() + 1));
                    start = i + 1;
                }
            }
            file.truncate(start);       // drops an unfinished last line, if any
            file.position(start);
            return events;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Returns only after the event is on disk. */
    public void append(Event event) {
        String body = event.encode();
        ByteBuffer line = ByteBuffer.wrap((checksum(body) + "\t" + body + "\n").getBytes(StandardCharsets.UTF_8));
        try {
            long end = file.position();
            try {
                while (line.hasRemaining()) {
                    file.write(line);
                }
                file.force(false);
            } catch (IOException e) {
                // For example a full disk. Remove the partial line, or the next event would run into it.
                file.truncate(end);
                throw e;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        try {
            file.close();       // also releases the lock
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Event parse(String line, int number) {
        int tab = line.indexOf('\t');
        if (tab < 0 || !line.substring(0, tab).equals(checksum(line.substring(tab + 1)))) {
            throw new IllegalStateException("The journal is damaged at line " + number + ".");
        }
        return Event.decode(line.substring(tab + 1));
    }

    private static String checksum(String text) {
        CRC32 crc = new CRC32();
        crc.update(text.getBytes(StandardCharsets.UTF_8));
        return String.format("%08x", crc.getValue());
    }
}
