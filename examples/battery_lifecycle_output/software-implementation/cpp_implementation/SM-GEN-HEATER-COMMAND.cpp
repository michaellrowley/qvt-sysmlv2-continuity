#include "SM-GEN-HEATER-COMMAND.hpp"

namespace BatteryLifecycle {

HeaterCommand HeaterCommandMachine::generate_heater_command(double temperatureC, bool sensorValid) {
    if (state_ == HeaterCommand::SAFE_OFF && ((!sensorValid))) {
        state_ = HeaterCommand::SAFE_OFF;
        return state_;
    }
    if (state_ == HeaterCommand::SAFE_OFF && ((temperatureC < 24.0))) {
        state_ = HeaterCommand::HEAT;
        return state_;
    }
    if (state_ == HeaterCommand::SAFE_OFF && ((temperatureC > 26.0))) {
        state_ = HeaterCommand::OFF;
        return state_;
    }
    if (state_ == HeaterCommand::SAFE_OFF && (((temperatureC >= 24.0) && (temperatureC <= 26.0)))) {
        state_ = HeaterCommand::HOLD;
        return state_;
    }
    if (state_ == HeaterCommand::HEAT && ((!sensorValid))) {
        state_ = HeaterCommand::SAFE_OFF;
        return state_;
    }
    if (state_ == HeaterCommand::HEAT && ((temperatureC > 26.0))) {
        state_ = HeaterCommand::OFF;
        return state_;
    }
    if (state_ == HeaterCommand::HEAT && (((temperatureC >= 24.0) && (temperatureC <= 26.0)))) {
        state_ = HeaterCommand::HOLD;
        return state_;
    }
    if (state_ == HeaterCommand::OFF && ((!sensorValid))) {
        state_ = HeaterCommand::SAFE_OFF;
        return state_;
    }
    if (state_ == HeaterCommand::OFF && ((temperatureC < 24.0))) {
        state_ = HeaterCommand::HEAT;
        return state_;
    }
    if (state_ == HeaterCommand::OFF && (((temperatureC >= 24.0) && (temperatureC <= 26.0)))) {
        state_ = HeaterCommand::HOLD;
        return state_;
    }
    if (state_ == HeaterCommand::HOLD && ((!sensorValid))) {
        state_ = HeaterCommand::SAFE_OFF;
        return state_;
    }
    if (state_ == HeaterCommand::HOLD && ((temperatureC < 24.0))) {
        state_ = HeaterCommand::HEAT;
        return state_;
    }
    if (state_ == HeaterCommand::HOLD && ((temperatureC > 26.0))) {
        state_ = HeaterCommand::OFF;
        return state_;
    }
    return state_;
}

} // namespace BatteryLifecycle
