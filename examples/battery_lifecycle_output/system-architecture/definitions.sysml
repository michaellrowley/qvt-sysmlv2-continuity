package 'Lifecycle System Architecture' {
    private import ScalarValues::*;

    private import 'Lifecycle Concept Of Operations'::*;

    part def <'DOMAIN-BMS'> Battery_Management_System {
        doc /* Battery Management System */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    part def <'SUB-THERMAL'> Battery_Thermal_Control {
        doc /* Battery Thermal Control */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    dependency DOMAIN_BMS_conopsRef_CONOPS_BMS_THERMAL
        from Battery_Management_System to Battery_thermal_control_operations;

    dependency SUB_THERMAL_domainRef_DOMAIN_BMS
        from Battery_Thermal_Control to Battery_Management_System;
}
