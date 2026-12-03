package 'Lifecycle Stakeholder Needs' {
    private import ScalarValues::*;

    concern def CONCERN_BMS_SAFETY {
        doc /* Battery thermal safety */
        attribute id : String = "CONCERN-BMS-SAFETY";
        attribute name : String = "Battery thermal safety";
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    concern def NEED_BMS_SAFETY {
        doc /* Battery safe operating range */
        attribute id : String = "NEED-BMS-SAFETY";
        attribute name : String = "Battery safe operating range";
        attribute revision : Integer = 1;
        attribute concernRef : String = "CONCERN-BMS-SAFETY";
        attribute status : String = "active";
    }

    concern def NEED_BMS_SENSOR_FAULT {
        doc /* Sensor fault safe-off */
        attribute id : String = "NEED-BMS-SENSOR-FAULT";
        attribute name : String = "Sensor fault safe-off";
        attribute revision : Integer = 1;
        attribute concernRef : String = "CONCERN-BMS-SAFETY";
        attribute status : String = "active";
    }
}
