package 'Lifecycle System Verification' {
    private import ScalarValues::*;

    private import 'Lifecycle System Requirements'::*;

    private import 'Lifecycle Component Verification'::*;

    verification def <'VP-BMS-THERMAL'> Battery_Thermal_Verification_Plan {
        doc /* Battery Thermal Verification Plan */
        attribute revision : Integer = 1;
        objective {
            verify requirement : Battery_temperature_range;
        }
        attribute status : String = "active";
    }

    metadata def <'VE-BMS-THERMAL'> Battery_Thermal_Verification_Evidence {
        doc /* Battery Thermal Verification Evidence */
        attribute revision : Integer = 1;
        attribute verdict : VerificationCases::VerdictKind = VerificationCases::VerdictKind::pass;
        attribute status : String = "active";
    }

    verification Battery_Thermal_Verification_Plan_usage : Battery_Thermal_Verification_Plan;

    metadata VE_BMS_THERMAL_testCaseRef_TC_LOW_TEMP : Battery_Thermal_Verification_Evidence about Low_temperature_requests_heat_usage;

    metadata VE_BMS_THERMAL_verificationPlanRef_VP_BMS_THERMAL : Battery_Thermal_Verification_Evidence about Battery_Thermal_Verification_Plan_usage;
}
