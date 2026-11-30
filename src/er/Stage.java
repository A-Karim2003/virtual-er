package er;

/*
  The stages a patient moves through during their ER journey.
*/
public enum Stage {
    AWAITING_TRIAGE,    // Booked at Reception, waiting to be seen by Triage
    BEING_TRIAGED,      // Currently being assessed by a Triage nurse
    IN_LIMBO,           // Waiting in limbo because the target wing/cubicle is full
    BEING_INVESTIGATED, // In a Major or Minor wing cubicle undergoing investigation
    DONE                // Investigation complete: discharged, in 24-hour observation, or admitted to a ward
}