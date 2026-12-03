package 'Lifecycle Release' {
    private import ScalarValues::*;

    metadata def RELEASE_BMS_THERMAL {
        doc /* Battery Thermal v1 */
        attribute id : String = "RELEASE-BMS-THERMAL";
        attribute name : String = "Battery Thermal v1";
        attribute revision : Integer = 1;
        attribute buildTargetRef : String = "BUILD-BMS-THERMAL";
        attribute status : String = "active";
    }

    metadata def BASELINE_BMS_THERMAL {
        doc /* Battery thermal baseline */
        attribute id : String = "BASELINE-BMS-THERMAL";
        attribute name : String = "Battery thermal baseline";
        attribute revision : Integer = 1;
        attribute conopsRef : String = "CONOPS-BMS-THERMAL";
        attribute requirementRef : String = "REQ-TEMP-RANGE";
        attribute releaseRef : String = "RELEASE-BMS-THERMAL";
        attribute status : String = "active";
    }
}
