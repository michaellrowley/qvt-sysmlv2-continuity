package 'Lifecycle Stakeholder Needs' {
    private import ScalarValues::*;

    concern def CONCERN_BMS_SAFETY {
        doc /* Battery thermal safety */
        // lifecycle status=active revision=1
    }

    concern def NEED_BMS_SAFETY {
        doc /* Battery safe operating range */
        // lifecycle status=active revision=1
    }

    concern def NEED_BMS_SENSOR_FAULT {
        doc /* Sensor fault safe-off */
        // lifecycle status=active revision=1
    }
}
