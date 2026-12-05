package 'Lifecycle System Requirements' {
    private import ScalarValues::*;

    private import 'Lifecycle Concept Of Operations'::*;

    private import 'Lifecycle Stakeholder Needs'::*;

    private import RequirementDerivation::*;

    private import 'Lifecycle System Architecture'::*;

    metadata def LifecycleOperationalContext;

    metadata def LifecycleRequirementSubsystemSubject;

    requirement def <'REQ-TEMP-RANGE'> Battery_temperature_range {
        doc /* Battery temperature range */
        doc /* Keep battery temperature between 20 C and 30 C. */
        attribute revision : Integer = 1;
        attribute statement : String = "Keep battery temperature between 20 C and 30 C.";
        attribute status : String = "active";
        subject domainSubject_DOMAIN_BMS : Battery_Management_System;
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
        subject domainSubject_DOMAIN_BMS_2 : Battery_Management_System;
        attribute sensorValid : Boolean;
        attribute heaterCommand : String;
        require constraint {
            not sensorValid implies heaterCommand == "SAFE_OFF"
        }
    }

    metadata <'REQ-TEMP-RANGE_conopsRef_CONOPS-BMS-THERMAL'> REQ_TEMP_RANGE_conopsRef_CONOPS_BMS_THERMAL : LifecycleOperationalContext about Battery_temperature_range, Battery_thermal_control_operations;

    metadata <'REQ-TEMP-RANGE_subsystemRefs_SUB-THERMAL'> REQ_TEMP_RANGE_subsystemRefs_SUB_THERMAL : LifecycleRequirementSubsystemSubject about Battery_temperature_range, Battery_Thermal_Control;

    metadata <'REQ-SENSOR-FAULT_conopsRef_CONOPS-BMS-THERMAL'> REQ_SENSOR_FAULT_conopsRef_CONOPS_BMS_THERMAL : LifecycleOperationalContext about Sensor_fault_safe_off_REQ_SENSOR_FAULT, Battery_thermal_control_operations;

    metadata <'REQ-SENSOR-FAULT_subsystemRefs_SUB-THERMAL'> REQ_SENSOR_FAULT_subsystemRefs_SUB_THERMAL : LifecycleRequirementSubsystemSubject about Sensor_fault_safe_off_REQ_SENSOR_FAULT, Battery_Thermal_Control;

    requirement Battery_temperature_range_usage : Battery_temperature_range;

    requirement Sensor_fault_safe_off_REQ_SENSOR_FAULT_usage : Sensor_fault_safe_off_REQ_SENSOR_FAULT;

    #derivation connection <'REQ-TEMP-RANGE_stakeholderNeedRefs_NEED-BMS-SAFETY'> REQ_TEMP_RANGE_derivedFrom_NEED_BMS_SAFETY {
        end #original ::> Battery_safe_operating_range_usage;
        end #derive ::> Battery_temperature_range_usage;
    }

    #derivation connection <'REQ-SENSOR-FAULT_stakeholderNeedRefs_NEED-BMS-SENSOR-FAULT'> REQ_SENSOR_FAULT_derivedFrom_NEED_BMS_SENSOR_FAULT {
        end #original ::> Sensor_fault_safe_off_usage;
        end #derive ::> Sensor_fault_safe_off_REQ_SENSOR_FAULT_usage;
    }
}
