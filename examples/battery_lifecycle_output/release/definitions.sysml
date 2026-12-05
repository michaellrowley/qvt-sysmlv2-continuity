package 'Lifecycle Release' {
    private import ScalarValues::*;

    private import 'Lifecycle Software Implementation'::*;

    private import 'Lifecycle Concept Of Operations'::*;

    private import 'Lifecycle System Requirements'::*;

    metadata def LifecycleOperationalContext_2;

    metadata def LifecycleBaselineRequirementReference;

    metadata def LifecycleBaselineReleaseReference;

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

    metadata RELEASE_BMS_THERMAL_buildTargetRef_BUILD_BMS_THERMAL : Battery_Thermal_v1 about Battery_Thermal_C__20_Build_instance;

    metadata <'BASELINE-BMS-THERMAL_conopsRef_CONOPS-BMS-THERMAL'> BASELINE_BMS_THERMAL_conopsRef_CONOPS_BMS_THERMAL : LifecycleOperationalContext_2 about Battery_thermal_baseline, Battery_thermal_control_operations;

    metadata <'BASELINE-BMS-THERMAL_requirementRef_REQ-TEMP-RANGE'> BASELINE_BMS_THERMAL_requirementRef_REQ_TEMP_RANGE : LifecycleBaselineRequirementReference about Battery_thermal_baseline, Battery_temperature_range;

    metadata <'BASELINE-BMS-THERMAL_releaseRef_RELEASE-BMS-THERMAL'> BASELINE_BMS_THERMAL_releaseRef_RELEASE_BMS_THERMAL : LifecycleBaselineReleaseReference about Battery_thermal_baseline, Battery_Thermal_v1;
}
