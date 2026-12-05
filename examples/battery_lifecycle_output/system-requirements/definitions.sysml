package 'Lifecycle System Requirements' {
    private import ScalarValues::*;

    private import 'Lifecycle Concept Of Operations'::*;

    private import 'Lifecycle Stakeholder Needs'::*;

    private import 'Lifecycle System Architecture'::*;

    requirement def <'REQ-TEMP-RANGE'> Battery_temperature_range {
        doc /* Battery temperature range */
        doc /* Keep battery temperature between 20 C and 30 C. */
        attribute revision : Integer = 1;
        attribute statement : String = "Keep battery temperature between 20 C and 30 C.";
        attribute status : String = "active";
        attribute temperatureC : Real;
        require constraint {
            temperatureC >= 20.0 and temperatureC <= 30.0
        }
    }

    requirement def <'REQ-SENSOR-FAULT'> Sensor_fault_safe_off_REQ_SENSOR_FAULT {
        doc /* Sensor fault safe-off */
        doc /* Enter safe-off when a temperature sensor fault is detected. */
        attribute revision : Integer = 1;
        attribute statement : String = "Enter safe-off when a temperature sensor fault is detected.";
        attribute status : String = "active";
        attribute sensorValid : Boolean;
        attribute heaterCommand : String;
        require constraint {
            not sensorValid implies heaterCommand == "SAFE_OFF"
        }
    }

    dependency REQ_TEMP_RANGE_conopsRef_CONOPS_BMS_THERMAL
        from Battery_temperature_range to Battery_thermal_control_operations;

    dependency REQ_TEMP_RANGE_stakeholderNeedRefs_NEED_BMS_SAFETY
        from Battery_temperature_range to Battery_safe_operating_range;

    dependency REQ_TEMP_RANGE_domainRef_DOMAIN_BMS
        from Battery_temperature_range to Battery_Management_System;

    dependency REQ_TEMP_RANGE_subsystemRefs_SUB_THERMAL
        from Battery_temperature_range to Battery_Thermal_Control;

    dependency REQ_SENSOR_FAULT_conopsRef_CONOPS_BMS_THERMAL
        from Sensor_fault_safe_off_REQ_SENSOR_FAULT to Battery_thermal_control_operations;

    dependency REQ_SENSOR_FAULT_stakeholderNeedRefs_NEED_BMS_SENSOR_FAULT
        from Sensor_fault_safe_off_REQ_SENSOR_FAULT to Sensor_fault_safe_off;

    dependency REQ_SENSOR_FAULT_domainRef_DOMAIN_BMS
        from Sensor_fault_safe_off_REQ_SENSOR_FAULT to Battery_Management_System;

    dependency REQ_SENSOR_FAULT_subsystemRefs_SUB_THERMAL
        from Sensor_fault_safe_off_REQ_SENSOR_FAULT to Battery_Thermal_Control;
}
