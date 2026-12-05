package 'Lifecycle Concept Of Operations' {
    private import ScalarValues::*;

    private import 'Lifecycle Stakeholder Needs'::*;

    metadata def LifecycleConopsStakeholderNeed;

    action def <'CONOPS-BMS-THERMAL'> Battery_thermal_control_operations {
        doc /* Battery thermal control operations */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    metadata <'CONOPS-BMS-THERMAL_stakeholderNeedRefs_NEED-BMS-SAFETY'> CONOPS_BMS_THERMAL_stakeholderNeedRefs_NEED_BMS_SAFETY : LifecycleConopsStakeholderNeed about Battery_thermal_control_operations, Battery_safe_operating_range;

    metadata <'CONOPS-BMS-THERMAL_stakeholderNeedRefs_NEED-BMS-SENSOR-FAULT'> CONOPS_BMS_THERMAL_stakeholderNeedRefs_NEED_BMS_SENSOR_FAULT : LifecycleConopsStakeholderNeed about Battery_thermal_control_operations, Sensor_fault_safe_off;
}
