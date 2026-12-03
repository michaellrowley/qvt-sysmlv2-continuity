package 'Lifecycle Release' {
    private import ScalarValues::*;

    private import 'Lifecycle Software Implementation'::*;

    private import 'Lifecycle Concept Of Operations'::*;

    private import 'Lifecycle System Requirements'::*;

    metadata def <'RELEASE-BMS-THERMAL'> Battery_Thermal_v1 {
        doc /* Battery Thermal v1 */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    metadata def <'BASELINE-BMS-THERMAL'> Battery_thermal_baseline {
        doc /* Battery thermal baseline */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    dependency RELEASE_BMS_THERMAL_buildTargetRef_BUILD_BMS_THERMAL
        from Battery_Thermal_v1 to Battery_Thermal_C__20_Build;

    dependency BASELINE_BMS_THERMAL_conopsRef_CONOPS_BMS_THERMAL
        from Battery_thermal_baseline to Battery_thermal_control_operations;

    dependency BASELINE_BMS_THERMAL_requirementRef_REQ_TEMP_RANGE
        from Battery_thermal_baseline to Battery_temperature_range;

    dependency BASELINE_BMS_THERMAL_releaseRef_RELEASE_BMS_THERMAL
        from Battery_thermal_baseline to Battery_Thermal_v1;
}
