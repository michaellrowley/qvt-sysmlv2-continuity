package 'Lifecycle System Architecture' {
    private import ScalarValues::*;

    private import 'Lifecycle Concept Of Operations'::*;

    private import 'Lifecycle Subsystem Detailed Design'::*;

    part def <'DOMAIN-BMS'> Battery_Management_System {
        doc /* Battery Management System */
        attribute revision : Integer = 1;
        attribute status : String = "active";
        part Battery_Thermal_Control_instance : Battery_Thermal_Control;
        perform action Battery_thermal_control_operations_performed : Battery_thermal_control_operations;
    }

    part def <'SUB-THERMAL'> Battery_Thermal_Control {
        doc /* Battery Thermal Control */
        attribute revision : Integer = 1;
        attribute status : String = "active";
        perform action Heater_state_behavior_performed_by_SUB_THERMAL : Heater_state_behavior;
    }

    part Battery_Management_System_instance : Battery_Management_System;

    part Battery_Thermal_Control_instance : Battery_Thermal_Control;
}
