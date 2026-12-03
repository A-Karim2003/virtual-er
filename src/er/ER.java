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
  The ER server: the hospital's control room.
  Accepts connections from Triage and Ambulances, gives each client its
  own thread, and keeps the record of every patient in the department.
  All changes to patients go through this class's synchronized methods.
*/
public class ER {
    public static final int PORT = 5050;

    private final Map<String, Patient> patients = new LinkedHashMap<>();
    private int nextIdNumber = 1;

    // An empty queue means the wing is full because all cubicles are taken
    private final BlockingQueue<Integer> majorsCubicles = createCubicles(Wing.MAJORS);
    private final BlockingQueue<Integer> minorsCubicles = createCubicles(Wing.MINORS);

    public static void main(String[] args) {
        new ER().start();
    }

    /** Accepts clients forever, starting one thread per client. */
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
            while ((line = reader.readLine()) != null) { // null = client disconnected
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
            default:
                return "ERROR|Unknown message";
        }
    }

    // Ambulance skips first 2 stages
    /* AMBULANCE|name|dob|condition  ->  OK|id, DUPLICATE or ERROR|reason */
    private String handleAmbulance(String[] parts) {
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
            changeStage(patient, Stage.IN_LIMBO);              // arrives at wing, same as an ambulance patient
            new Thread(() -> investigate(patient)).start();    // same wing code as ambulance patients
        }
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
                cubicle = cubicles.take();     // wait in limbo until a cubicle is freed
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
}