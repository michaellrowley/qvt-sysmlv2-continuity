package 'Lifecycle Subsystem Detailed Design' {
    private import ScalarValues::*;

    private import 'Lifecycle System Requirements'::*;

    action def <'BEH-HEATER-CONTROL'> Heater_state_behavior {
        doc /* Heater state behavior */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    action Heater_state_behavior_usage : Heater_state_behavior;

    satisfy requirement BEH_HEATER_CONTROL_satisfies_REQ_TEMP_RANGE : Battery_temperature_range by Heater_state_behavior_usage;
}
