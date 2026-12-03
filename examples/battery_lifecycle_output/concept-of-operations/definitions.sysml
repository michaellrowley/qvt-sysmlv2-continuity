package 'Lifecycle Concept Of Operations' {
    private import ScalarValues::*;

    action def CONOPS_BMS_THERMAL {
        doc /* Battery thermal control operations */
        attribute id : String = "CONOPS-BMS-THERMAL";
        attribute name : String = "Battery thermal control operations";
        attribute revision : Integer = 1;
        attribute stakeholderNeedRefs_1 : String = "NEED-BMS-SAFETY";
        attribute stakeholderNeedRefs_2 : String = "NEED-BMS-SENSOR-FAULT";
        attribute status : String = "active";
    }
}
