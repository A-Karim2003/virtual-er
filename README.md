# Virtual ER

A multi-process Java simulation of an A&E (emergency room) department. Patients arrive by walking in or by ambulance, get triaged, wait for a cubicle and receive a final outcome, while a live dashboard in the terminal shows where everyone is.

Built with plain Java sockets and threads, with no external libraries.

## Features

- Four independent programs communicating over TCP sockets with a simple text protocol
- Three triage nurses working concurrently from a shared queue
- Two wings with limited capacity (5 Majors, 10 Minors cubicles); patients wait in limbo when a wing is full
- Walk-in and ambulance patients compete for the same cubicles
- Live terminal dashboard showing each patient's stage and timings
- Duplicate bookings ignored and invalid input rejected
- Clean shutdown with end-of-run statistics

## Architecture

```
Reception ──(5051)──▶ Triage ──(5050)──▶ ER ◀──(5050)── Ambulance
 client              server + client    server          client
```

| Program | Role | Threads |
|---|---|---|
| **ER** | Tracks every patient, runs both wings, draws the dashboard | Accept loop, one per client, one per patient in a wing, dashboard |
| **Triage** | Registers walk-ins with the ER and triages them | Reception reader, 3 nurses |
| **Reception** | Reads patients from a file or standard input | Main only |
| **Ambulance** | Sends one patient directly to the ER | Main only |

### Protocol

One line of text per message, fields separated by `|`, with the message type first.

| From → To | Message | Reply |
|---|---|---|
| Reception → Triage | `PATIENT|name|dob|condition`, `END` | none |
| Triage → ER | `WALK_IN|name|dob|condition` | `OK|id` or `DUPLICATE` |
| Triage → ER | `TRIAGE_START|id`, `TRIAGE_DONE|id`, `END` | none |
| Ambulance → ER | `AMBULANCE|name|dob|condition` | `OK|id`, `DUPLICATE`, `CLOSED` or `ERROR|reason` |

### Design notes

- Each wing is a fair `BlockingQueue` of free cubicle numbers. An empty queue means the wing is full, and patients wait in `take()` until a cubicle is returned.
- Triage uses a `LinkedBlockingQueue` with exactly three nurse threads, so no more than three patients are triaged at once.
- All patient data lives in the ER and is accessed through `synchronized` methods, including the dashboard.

## Getting started

### Requirements

- JDK 11 or later
- A terminal that supports ANSI escape codes (macOS Terminal, Linux terminals, Windows Terminal)

### Build

```bash
git clone https://github.com/A-Karim2003/virtual-er.git
cd virtual-er
javac -d out src/*/*.java
```

### Run

Start each program in its own terminal, in this order:

```bash
java -cp out er.ER
java -cp out triage.Triage
java -cp out reception.Reception patients.txt
```

Send ambulances while triage is still running:

```bash
java -cp out ambulance.Ambulance "Tom Reed" "1960-01-20" "Head Injury"
```

Reception can also be run without a file argument. Type one patient per line and `END` to finish.

### Input format

```
"John Smith", "2001-10-13", "Head Injury"
```

| Condition | Wing | Investigation | Outcomes |
|---|---|---|---|
| Chest Pain | Majors | 1–3 h | 70% home, 10% observation, 20% ward |
| Head Injury | Majors | 1 h | 100% observation |
| Ankle Sprain | Minors | 2–4 h | 80% home, 20% ward |
| Fever | Minors | 1 h | 90% home, 10% observation |

One real second represents one simulated minute. The included `patients.txt` overflows both wings and takes about 4–5 minutes to run.

## Project structure

```
src/
├── er/          ER server, Dashboard, Patient, Stage
├── triage/      Triage server and nurse threads
├── reception/   Reception client
├── ambulance/   Ambulance client
└── shared/      MedicalCondition, Wing, Outcome
```

## Limitations

- The dashboard needs a terminal around 135 characters wide.
- Names containing a comma or `|` are not supported.
- Triage accepts one Reception connection per run.
- The ER starts one thread per patient, which suits this scale but would need a thread pool for larger loads.

