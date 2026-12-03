package 'Lifecycle Concept Of Operations' {
    private import ScalarValues::*;

    private import 'Lifecycle Stakeholder Needs'::*;

    action def <'CONOPS-BMS-THERMAL'> Battery_thermal_control_operations {
        doc /* Battery thermal control operations */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    dependency CONOPS_BMS_THERMAL_stakeholderNeedRefs_NEED_BMS_SAFETY
        from Battery_thermal_control_operations to Battery_safe_operating_range;

    dependency CONOPS_BMS_THERMAL_stakeholderNeedRefs_NEED_BMS_SENSOR_FAULT
        from Battery_thermal_control_operations to Sensor_fault_safe_off;
}
