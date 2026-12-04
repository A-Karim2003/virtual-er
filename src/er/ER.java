package er;

import shared.MedicalCondition;
import shared.Outcome;
import shared.Wing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/*

  The ER server: Accepts connections from Triage and Ambulances, gives each
  client its own thread, and keeps the record of every patient in the department.
  All changes to patients go through this class's synchronized methods.
*/
public class ER {
    public static final int PORT = 5050;

    private final Map<String, Patient> patients = new LinkedHashMap<>();
    private int nextIdNumber = 1;

    // An empty queue means the wing is full because all cubicles are taken
    private final BlockingQueue<Integer> majorsCubicles = createCubicles(Wing.MAJORS);
    private final BlockingQueue<Integer> minorsCubicles = createCubicles(Wing.MINORS);

    private boolean closed = false;    // true once Triage sends END, so no new ambulances
    private int limboIncidents = 0;   // how many times a patient found their wing full
    private long totalLimboSeconds = 0;    // total time all patients spent waiting in limbo

    public static void main(String[] args) {
        new ER().start();
    }

    /* Accepts clients forever, starting one thread per client. */
    private void start() {
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("ER open on port " + PORT);

            Dashboard dashboard = new Dashboard(this);
            new Thread(() -> dashboard.refreshEverySecond()).start();


            while (true) {
                Socket clientSocket = serverSocket.accept();   // waits for a client
                new Thread(() -> handleClient(clientSocket)).start();
            }
        } catch (IOException e) {
            System.out.println("ER server error: " + e.getMessage());
        }
    }

    /* Runs in its own thread: reads one client's messages and replies to each. */
    private void handleClient(Socket clientSocket) {
        try (clientSocket;
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(clientSocket.getInputStream()));
             PrintWriter writer = new PrintWriter(clientSocket.getOutputStream(), true)) {

            String line;
            while ((line = reader.readLine()) != null) {
                String reply = handleMessage(line);

                if (reply != null) writer.println(reply); // Notifications (TRIAGE_START/DONE) get no reply
            }
        } catch (IOException e) {
            System.out.println("Client connection error: " + e.getMessage());
        }
    }

    /* Works out what a message means and returns the reply to send back. */
    private String handleMessage(String line) {
        String[] parts = line.split("\\|");

        switch (parts[0]) {
            case "AMBULANCE":
                return handleAmbulance(parts);
            case "WALK_IN":
                return handleWalkIn(parts);
            case "TRIAGE_START":
                return handleTriageStart(parts);
            case "TRIAGE_DONE":
                return handleTriageDone(parts); // starts investigation
            case "END":
                return handleEnd();             // Triage has finished, so close to new patients
            default:
                return "ERROR|Unknown message";
        }
    }

    // Ambulance skips first 2 stages
    /* AMBULANCE|name|dob|condition  ->  OK|id, DUPLICATE, CLOSED or ERROR|reason */
    private String handleAmbulance(String[] parts) {
        if (isClosed()) return "CLOSED"; // ambulances must arrive before the ER closes

        if (parts.length != 4) return "ERROR|Expected name, date of birth and condition";

        MedicalCondition condition = MedicalCondition.fromLabel(parts[3]);
        if (condition == null) return "ERROR|Unknown condition";

        // arrive at the wing in limbo until investigate() gets them a cubicle
        Patient patient = registerPatient(parts[1], parts[2], condition, Stage.IN_LIMBO);
        if (patient == null) return "DUPLICATE";

        // investigation means assessment of condition
        new Thread(() -> investigate(patient)).start();
        return "OK|" + patient.getId();
    }

    /* WALK_IN|name|dob|condition  ->  OK|id, DUPLICATE or ERROR|reason
       Sent by Triage when Reception passes it a patient. */
    private String handleWalkIn(String[] parts) {
        if (parts.length != 4) return "ERROR|Expected name, date of birth and condition";

        MedicalCondition condition = MedicalCondition.fromLabel(parts[3]);
        if (condition == null) return "ERROR|Unknown condition";

        // waits in Triage's queue; no investigation until triage is done
        Patient patient = registerPatient(parts[1], parts[2], condition, Stage.AWAITING_TRIAGE);
        if (patient == null) return "DUPLICATE";

        return "OK|" + patient.getId();
    }

    /* TRIAGE_START|id: a nurse has started triaging this patient. No reply. */
    private String handleTriageStart(String[] parts) {
        Patient patient = findPatient(parts[1]);
        if (patient != null) changeStage(patient, Stage.BEING_TRIAGED);
        return null;
    }

    /* TRIAGE_DONE|id: triage finished, so send the patient to their wing. No reply. */
    private String handleTriageDone(String[] parts) {
        Patient patient = findPatient(parts[1]);
        if (patient != null) {
            changeStage(patient, Stage.IN_LIMBO);
            new Thread(() -> investigate(patient)).start();
        }
        return null;
    }

    /* every walk-in has been triaged. Stop accepting ambulances.
       Patients still in the wings carry on. */
    private String handleEnd() {
        closeForNewPatients();
        return null;
    }

    private synchronized Patient registerPatient(String name, String dateOfBirth,
                                                 MedicalCondition condition, Stage firstStage) {
        for (Patient p : patients.values()) {
            boolean isSamePerson = p.getName().equals(name) && p.getDateOfBirth().equals(dateOfBirth);
            if (isSamePerson && p.getStage() != Stage.DONE) return null;
        }

        String id = "P" + nextIdNumber++;
        Patient patient = new Patient(id, name, dateOfBirth, condition, firstStage);
        patients.put(id, patient);
        return patient;
    }

    /* Finds a patient by ID, or null if there is no such patient. */
    private synchronized Patient findPatient(String id) {
        return patients.get(id);
    }

    /* Creates a wing's queue of free cubicles, numbered 1 to N (5 for Majors, 10 for Minors). */
    private static BlockingQueue<Integer> createCubicles(Wing wing) {
        BlockingQueue<Integer> cubicles = new ArrayBlockingQueue<>(wing.getCubicles(), true); // first come, first served
        for (int i = 1; i <= wing.getCubicles(); i++) {
            cubicles.add(i);
        }
        return cubicles;
    }

    /* Every patient, in arrival order. Callers must hold the ER's lock while reading them. */
    Collection<Patient> getPatients() {
        return patients.values();
    }

    /*
      Gets a cubicle or waits in limbo if the wing is full.
      gets an outcome, then frees the cubicle for the next patient.
     */
    private void investigate(Patient patient) {
        // referencing queues created above
        BlockingQueue<Integer> cubicles =
                (patient.getWing() == Wing.MAJORS) ? majorsCubicles : minorsCubicles;
        try {
            Integer cubicle = cubicles.poll();  // try for a free cubicle without waiting
            if (cubicle == null) {
                long limboStartTime = System.currentTimeMillis(); // the wing is full
                cubicle = cubicles.take();     // wait in limbo until a cubicle is freed
                recordLimbo((System.currentTimeMillis() - limboStartTime) / 1000);
            }

            changeStage(patient, Stage.BEING_INVESTIGATED);
            Thread.sleep(patient.getCondition().randomInvestigationMinutes() * 1000L);

            MedicalCondition condition = patient.getCondition();
            Outcome outcome = condition.randomOutcome();
            finishPatient(patient, outcome);

            cubicles.put(cubicle);      // free the cubicle for the next patient
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /* Synchronized so Dashboard reads cannot overlap with patient updates,
   ensuring it never reads partially updated patient data. */
    private synchronized void changeStage(Patient patient, Stage stage) {
        patient.setStage(stage);
    }

    /* Records a patient's final outcome and ends their journey. */
    private synchronized void finishPatient(Patient patient, Outcome outcome) {
        patient.setOutcome(outcome);
        patient.setStage(Stage.DONE);
    }

    // ---------------- closing and statistics ---------------- //

    /* Called when Triage sends END: from now on, ambulances are turned away. */
    private void closeForNewPatients() {
        closed = true;
    }

    private boolean isClosed() {
        return closed;
    }

    /* Adds one limbo incident and the time that patient waited (many investigation threads call this). */
    private synchronized void recordLimbo(long secondsWaited) {
        limboIncidents++;
        totalLimboSeconds += secondsWaited;
    }

    /* True once the ER is closed AND every patient has a final outcome. Checked by the Dashboard. */
    synchronized boolean isFinished() {
        if (!closed) return false;
        for (Patient patient : patients.values()) {
            if (patient.getStage() != Stage.DONE) return false;
        }
        return true;
    }

    synchronized String buildStatistics() {
        int majorsCount = 0;
        int minorsCount = 0;
        long majorsTotalSeconds = 0;
        long minorsTotalSeconds = 0;

        for (Patient patient : patients.values()) {
            if (patient.getWing() == Wing.MAJORS) {
                majorsCount++;
                majorsTotalSeconds += patient.totalSeconds();
            } else {
                minorsCount++;
                minorsTotalSeconds += patient.totalSeconds();
            }
        }

        long majorsAverage = (majorsCount == 0) ? 0 : majorsTotalSeconds / majorsCount;
        long minorsAverage = (minorsCount == 0) ? 0 : minorsTotalSeconds / minorsCount;

        return "========== ER CLOSED: STATISTICS (times in minutes) ==========\n"
                + "Patients seen:                 " + patients.size() + "\n"
                + "Majors / Minors:               " + majorsCount + " / " + minorsCount + "\n"
                + "Average completion (Majors):   " + majorsAverage + "\n"
                + "Average completion (Minors):   " + minorsAverage + "\n"
                + "Limbo incidents:               " + limboIncidents + "\n"
                + "Total time in limbo:           " + totalLimboSeconds + "\n";
    }
}