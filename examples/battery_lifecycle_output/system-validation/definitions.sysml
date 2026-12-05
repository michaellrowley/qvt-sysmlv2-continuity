package 'Lifecycle System Validation' {
    private import ScalarValues::*;

    private import 'Lifecycle Concept Of Operations'::*;

    verification def <'VAL-BMS-COLD-START'> Cold_start_validation {
        doc /* Cold-start validation */
        attribute revision : Integer = 1;
        attribute status : String = "active";
        perform action Battery_thermal_control_operations_performed_2 : Battery_thermal_control_operations;
    }

    verification Cold_start_validation_usage : Cold_start_validation;
}
