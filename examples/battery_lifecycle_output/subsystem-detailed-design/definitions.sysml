package 'Lifecycle Subsystem Detailed Design' {
    private import ScalarValues::*;

    private import 'Lifecycle System Architecture'::*;

    private import 'Lifecycle System Requirements'::*;

    action def <'BEH-HEATER-CONTROL'> Heater_state_behavior {
        doc /* Heater state behavior */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    dependency BEH_HEATER_CONTROL_subsystemRefs_SUB_THERMAL
        from Heater_state_behavior to Battery_Thermal_Control;

    dependency BEH_HEATER_CONTROL_requirementRef_REQ_TEMP_RANGE
        from Heater_state_behavior to Battery_temperature_range;
}
