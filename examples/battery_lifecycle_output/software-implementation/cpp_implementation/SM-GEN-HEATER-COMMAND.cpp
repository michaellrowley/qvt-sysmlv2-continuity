#include "SM-GEN-HEATER-COMMAND.hpp"

namespace BatteryLifecycle {

SmGenHeaterCommandState SmGenHeaterCommandMachine::step(double temperatureC, bool sensorValid) {
    if (state_ == SmGenHeaterCommandState::SAFE_OFF && ((!sensorValid))) {
        state_ = SmGenHeaterCommandState::SAFE_OFF;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::SAFE_OFF && ((temperatureC < 24.0))) {
        state_ = SmGenHeaterCommandState::HEAT;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::SAFE_OFF && ((temperatureC > 26.0))) {
        state_ = SmGenHeaterCommandState::OFF;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::SAFE_OFF && (((temperatureC >= 24.0) && (temperatureC <= 26.0)))) {
        state_ = SmGenHeaterCommandState::HOLD;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::HEAT && ((!sensorValid))) {
        state_ = SmGenHeaterCommandState::SAFE_OFF;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::HEAT && ((temperatureC > 26.0))) {
        state_ = SmGenHeaterCommandState::OFF;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::HEAT && (((temperatureC >= 24.0) && (temperatureC <= 26.0)))) {
        state_ = SmGenHeaterCommandState::HOLD;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::OFF && ((!sensorValid))) {
        state_ = SmGenHeaterCommandState::SAFE_OFF;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::OFF && ((temperatureC < 24.0))) {
        state_ = SmGenHeaterCommandState::HEAT;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::OFF && (((temperatureC >= 24.0) && (temperatureC <= 26.0)))) {
        state_ = SmGenHeaterCommandState::HOLD;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::HOLD && ((!sensorValid))) {
        state_ = SmGenHeaterCommandState::SAFE_OFF;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::HOLD && ((temperatureC < 24.0))) {
        state_ = SmGenHeaterCommandState::HEAT;
        return state_;
    }
    if (state_ == SmGenHeaterCommandState::HOLD && ((temperatureC > 26.0))) {
        state_ = SmGenHeaterCommandState::OFF;
        return state_;
    }
    return state_;
}

} // namespace BatteryLifecycle
