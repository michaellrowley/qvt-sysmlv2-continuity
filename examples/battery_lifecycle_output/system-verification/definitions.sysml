package 'Lifecycle System Verification' {
    private import ScalarValues::*;

    verification def VP_BMS_THERMAL {
        doc /* Battery Thermal Verification Plan */
        attribute id : String = "VP-BMS-THERMAL";
        attribute name : String = "Battery Thermal Verification Plan";
        attribute revision : Integer = 1;
        attribute requirementRef : String = "REQ-TEMP-RANGE";
        attribute status : String = "active";
    }

    metadata def VE_BMS_THERMAL {
        doc /* Battery Thermal Verification Evidence */
        attribute id : String = "VE-BMS-THERMAL";
        attribute name : String = "Battery Thermal Verification Evidence";
        attribute revision : Integer = 1;
        attribute testCaseRef : String = "TC-LOW-TEMP";
        attribute verificationPlanRef : String = "VP-BMS-THERMAL";
        attribute result : String = "pass";
        attribute status : String = "active";
    }
}
