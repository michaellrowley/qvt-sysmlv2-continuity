package 'Lifecycle Stakeholder Needs' {
    private import ScalarValues::*;

    concern def <'CONCERN-BMS-SAFETY'> Battery_thermal_safety {
        doc /* Battery thermal safety */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    concern def <'NEED-BMS-SAFETY'> Battery_safe_operating_range {
        doc /* Battery safe operating range */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    concern def <'NEED-BMS-SENSOR-FAULT'> Sensor_fault_safe_off {
        doc /* Sensor fault safe-off */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    dependency NEED_BMS_SAFETY_concernRef_CONCERN_BMS_SAFETY
        from Battery_safe_operating_range to Battery_thermal_safety;

    dependency NEED_BMS_SENSOR_FAULT_concernRef_CONCERN_BMS_SAFETY
        from Sensor_fault_safe_off to Battery_thermal_safety;
}
