package 'Lifecycle System Validation' {
    private import ScalarValues::*;

    action def VAL_BMS_COLD_START {
        doc /* Cold-start validation */
        attribute id : String = "VAL-BMS-COLD-START";
        attribute name : String = "Cold-start validation";
        attribute revision : Integer = 1;
        attribute conopsRef : String = "CONOPS-BMS-THERMAL";
        attribute status : String = "active";
    }
}
