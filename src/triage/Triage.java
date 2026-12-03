
package triage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The Triage department: the middleman between Reception and the ER.
 * A server for Reception and a client of the ER. Each patient from
 * Reception is registered with the ER, then waits in a queue until one
 * of 3 nurse threads triages them. Every step is reported to the ER,
 * which keeps track of all patients.
 */
public class Triage {
    private static final int TRIAGE_PORT = 5051;   // Reception connects here
    private static final int ER_PORT = 5050;
    private static final int NUMBER_OF_NURSES = 3;
    private static final int TRIAGE_MIN_MINUTES = 5;
    private static final int TRIAGE_MAX_MINUTES = 15;

    private final BlockingQueue<String> patientsWaitingForTriage = new LinkedBlockingQueue<>();
    private PrintWriter erWriter;

    public static void main(String[] args) {
        new Triage().start();
    }

    /** Connects to the ER, starts the nurses, then handles Reception. */
    private void start() {
        try (Socket erSocket = new Socket("localhost", ER_PORT);
             BufferedReader fromER = new BufferedReader(
                     new InputStreamReader(erSocket.getInputStream()));
             PrintWriter writer = new PrintWriter(erSocket.getOutputStream(), true);
             ServerSocket serverSocket = new ServerSocket(TRIAGE_PORT)) {

            erWriter = writer;   // stored in a field so the nurse threads can use it too

            for (int i = 0; i < NUMBER_OF_NURSES; i++) {
                new Thread(() -> nurseWork()).start();
            }

            System.out.println("Triage ready: " + NUMBER_OF_NURSES + " nurses, waiting for Reception on port " + TRIAGE_PORT);

            readPatientsFromReception(serverSocket, fromER);

        } catch (ConnectException e) {
            System.out.println("Could not reach the ER: is it running?");
        } catch (IOException e) {
            System.out.println("Triage error: " + e.getMessage());
        }
    }

    /** Accepts Reception's connection and processes incoming patient messages. */
    private void readPatientsFromReception(ServerSocket serverSocket, BufferedReader fromER) throws IOException {
        try (Socket receptionSocket = serverSocket.accept();   // waits for Reception
             BufferedReader fromReception = new BufferedReader(
                     new InputStreamReader(receptionSocket.getInputStream()))) {

            System.out.println("Reception connected");

            String line;
            while ((line = fromReception.readLine()) != null) {
                if (line.equals("END")) break;   // Stage 9 will close the ER properly
                registerAndQueue(line, fromER);
            }
        }
    }

    /**
     * Registers one patient from Reception with the ER, then adds them to
     * the waiting queue. Reception sends: PATIENT|name|dob|condition
     */
    private void registerAndQueue(String line, BufferedReader fromER) throws IOException {
        String[] parts = line.split("\\|");
        if (parts.length != 4 || !parts[0].equals("PATIENT")) {
            System.out.println("Skipped bad message: " + line);
            return;
        }

        sendToER("WALK_IN|" + parts[1] + "|" + parts[2] + "|" + parts[3]);
        String reply = fromER.readLine();   // only this thread reads from the ER, so replies can't get mixed up

        if (reply != null && reply.startsWith("OK|")) {
            String patientId = reply.substring(3);
            patientsWaitingForTriage.add(patientId);
            System.out.println(patientId + " (" + parts[1] + ") is waiting for triage");
        } else {
            System.out.println("Not added: " + parts[1] + " (ER replied " + reply + ")");
        }
    }

    /** Runs in each of the 3 nurse threads: triages the next waiting patient, forever. */
    private void nurseWork() {
        try {
            while (true) {
                String patientId = patientsWaitingForTriage.take();
                sendToER("TRIAGE_START|" + patientId);

                int triageMinutes = ThreadLocalRandom.current()
                        .nextInt(TRIAGE_MIN_MINUTES, TRIAGE_MAX_MINUTES + 1);
                // 5 to 15
                Thread.sleep(triageMinutes * 1000L);

                sendToER("TRIAGE_DONE|" + patientId);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The only way any thread sends to the ER: one thread at a time, so messages never mix. */
    private synchronized void sendToER(String message) {
        erWriter.println(message);
    }
}
