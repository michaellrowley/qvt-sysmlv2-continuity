package 'Lifecycle Stakeholder Needs' {
    private import ScalarValues::*;

    metadata def LifecycleConcernRole;

    metadata def LifecycleStakeholderNeedRole;

    metadata def LifecycleConcernReference;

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

    metadata <'NEED-BMS-SAFETY_concernRef_CONCERN-BMS-SAFETY'> NEED_BMS_SAFETY_concernRef_CONCERN_BMS_SAFETY : LifecycleConcernReference about Battery_safe_operating_range, Battery_thermal_safety;

    metadata <'NEED-BMS-SENSOR-FAULT_concernRef_CONCERN-BMS-SAFETY'> NEED_BMS_SENSOR_FAULT_concernRef_CONCERN_BMS_SAFETY : LifecycleConcernReference about Sensor_fault_safe_off, Battery_thermal_safety;

    concern Battery_safe_operating_range_usage : Battery_safe_operating_range;

    concern Sensor_fault_safe_off_usage : Sensor_fault_safe_off;

    metadata LifecycleConcernRole about Battery_thermal_safety;

    metadata LifecycleStakeholderNeedRole about Battery_safe_operating_range;

    metadata LifecycleStakeholderNeedRole about Sensor_fault_safe_off;
}
