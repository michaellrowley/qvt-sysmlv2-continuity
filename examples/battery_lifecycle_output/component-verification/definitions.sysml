package 'Lifecycle Component Verification' {
    private import ScalarValues::*;

    verification def TS_BMS_THERMAL {
        doc /* Battery Thermal Component Tests */
        // lifecycle status=active revision=1
    }

    verification def TC_LOW_TEMP {
        doc /* Low temperature requests heat */
        // lifecycle status=active revision=1
    }

    verification def TC_SENSOR_FAULT {
        doc /* Sensor fault requests safe-off */
        // lifecycle status=active revision=1
    }
}
