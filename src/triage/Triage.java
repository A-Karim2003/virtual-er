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

/*
  The Triage department: the middleman between Reception and the ER.
  A server for Reception and a client of the ER. Each patient from
  Reception is registered with the ER, then waits in a queue until one
  of 3 nurse threads triages them. Every step is reported to the ER,
  which keeps track of all patients. Once Reception sends END and every
  patient has been triaged, Triage stops its nurses, tells the ER and exits.
 */
public class Triage {
    private static final int TRIAGE_PORT = 5051;   // Reception connects here
    private static final int ER_PORT = 5050;
    private static final int NUMBER_OF_NURSES = 3;
    private static final int TRIAGE_MIN_MINUTES = 5;
    private static final int TRIAGE_MAX_MINUTES = 15;

    private final BlockingQueue<String> patientsWaitingForTriage = new LinkedBlockingQueue<>();
    private final Thread[] nurses = new Thread[NUMBER_OF_NURSES];
    private PrintWriter erWriter;
    private int patientsInTriage = 0;   // waiting + being triaged; 0 means triage is finished

    public static void main(String[] args) {
        new Triage().start();
    }

    /* Connects to the ER, starts the nurses, handles Reception, then finishes once all patients are triaged. */
    private void start() {
        try (Socket erSocket = new Socket("localhost", ER_PORT);
             BufferedReader fromER = new BufferedReader(
                     new InputStreamReader(erSocket.getInputStream()));
             PrintWriter writer = new PrintWriter(erSocket.getOutputStream(), true);
             ServerSocket serverSocket = new ServerSocket(TRIAGE_PORT)) {

            erWriter = writer;   // stored in a field so the nurse threads can use it too

            for (int i = 0; i < NUMBER_OF_NURSES; i++) {
                nurses[i] = new Thread(() -> nurseWork()); // used for interrupting thread later
                nurses[i].start();
            }

            System.out.println("Triage ready: " + NUMBER_OF_NURSES + " nurses, waiting for Reception on port " + TRIAGE_PORT);

            readPatientsFromReception(serverSocket, fromER);   // returns once Reception sends END

            System.out.println("Reception finished: waiting for nurses to finish");
            waitUntilTriageFinished();
            stopNurses(); // otherwise nurses are stuck waiting for patients

            sendToER("END");   // tells the ER no more walk-in patients are coming
            System.out.println("All patients triaged: told the ER, Triage closing");

        } catch (ConnectException e) {
            System.out.println("Could not reach the ER: is it running?");
        } catch (IOException e) {
            System.out.println("Triage error: " + e.getMessage());
        }
        // only here, after END was sent, is the connection to the ER closed
    }

    /* Accepts Reception's connection and processes incoming patient messages until END. */
    private void readPatientsFromReception(ServerSocket serverSocket, BufferedReader fromER) throws IOException {
        try (Socket receptionSocket = serverSocket.accept();
             BufferedReader fromReception = new BufferedReader(
                     new InputStreamReader(receptionSocket.getInputStream()))) {

            System.out.println("Reception connected");

            String line;
            while ((line = fromReception.readLine()) != null) {
                if (line.equals("END")) break;
                registerAndQueue(line, fromER);
            }
        }
    }

    /*
       Registers one patient from Reception with the ER, then adds them to
       the waiting queue. Reception sends: PATIENT|name|dob|condition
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

            patientEnteredTriage();
            patientsWaitingForTriage.add(patientId);
            System.out.println(patientId + " (" + parts[1] + ") is waiting for triage");
        } else {
            System.out.println("Not added: " + parts[1] + " (ER replied " + reply + ")");
        }
    }

    /* Runs in each of the 3 nurse threads: triages the next waiting patient until stopped. */
    private void nurseWork() {
        try {
            while (true) {
                String patientId = patientsWaitingForTriage.take();
                sendToER("TRIAGE_START|" + patientId);

                int triageMinutes = ThreadLocalRandom.current()
                        .nextInt(TRIAGE_MIN_MINUTES, TRIAGE_MAX_MINUTES + 1);   // 5 to 15
                Thread.sleep(triageMinutes * 1000L);

                sendToER("TRIAGE_DONE|" + patientId);
                patientLeftTriage();   // only after DONE has been sent
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /* Waits until every patient has been triaged, checking twice a second. */
    private void waitUntilTriageFinished() {
        try {
            while (!isTriageFinished()) {
                Thread.sleep(500);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /* Tells each nurse to stop, then waits for all of them to finish. */
    private void stopNurses() {
        for (Thread nurse : nurses) {
            nurse.interrupt();   // wakes the nurse from take(), so its loop ends
        }
    }

    // The counter is changed by the main thread and all 3 nurses, so every access is synchronized
    private synchronized void patientEnteredTriage() { patientsInTriage++; }
    private synchronized void patientLeftTriage() { patientsInTriage--; }
    private synchronized boolean isTriageFinished() { return patientsInTriage == 0; }

    /** The only way any thread sends to the ER: one thread at a time, so messages never mix. */
    private synchronized void sendToER(String message) {
        erWriter.println(message);
    }
}