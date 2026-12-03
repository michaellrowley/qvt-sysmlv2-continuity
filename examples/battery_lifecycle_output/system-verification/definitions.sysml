package 'Lifecycle System Verification' {
    private import ScalarValues::*;

    private import 'Lifecycle System Requirements'::*;

    private import 'Lifecycle Component Verification'::*;

    verification def <'VP-BMS-THERMAL'> Battery_Thermal_Verification_Plan {
        doc /* Battery Thermal Verification Plan */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    metadata def <'VE-BMS-THERMAL'> Battery_Thermal_Verification_Evidence {
        doc /* Battery Thermal Verification Evidence */
        attribute revision : Integer = 1;
        attribute result : String = "pass";
        attribute status : String = "active";
    }

    dependency VP_BMS_THERMAL_requirementRef_REQ_TEMP_RANGE
        from Battery_Thermal_Verification_Plan to Battery_temperature_range;

    dependency VE_BMS_THERMAL_testCaseRef_TC_LOW_TEMP
        from Battery_Thermal_Verification_Evidence to Low_temperature_requests_heat;

    dependency VE_BMS_THERMAL_verificationPlanRef_VP_BMS_THERMAL
        from Battery_Thermal_Verification_Evidence to Battery_Thermal_Verification_Plan;
}
