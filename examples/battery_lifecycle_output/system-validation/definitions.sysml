package 'Lifecycle System Validation' {
    private import ScalarValues::*;

    private import 'Lifecycle Concept Of Operations'::*;

    action def <'VAL-BMS-COLD-START'> Cold_start_validation {
        doc /* Cold-start validation */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    dependency VAL_BMS_COLD_START_conopsRef_CONOPS_BMS_THERMAL
        from Cold_start_validation to Battery_thermal_control_operations;
}
