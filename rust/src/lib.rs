#![cfg_attr(all(target_os = "android", not(test)), no_std)]

const NONE: i32 = -1;

fn distance_from(angle: i32, rotation: i32) -> i32 {
    let center = (360 - rotation * 90) % 360;
    let distance = (angle - center).abs();
    distance.min(360 - distance)
}

pub fn detect_rotation(angle: i32, previous: i32, sensitivity: i32) -> i32 {
    if !(0..360).contains(&angle) {
        return NONE;
    }
    let enter_degrees = match sensitivity {
        0 => 17,
        2 => 31,
        _ => 24,
    };
    let exit_degrees = enter_degrees + 11;
    if (0..4).contains(&previous) && distance_from(angle, previous) <= exit_degrees {
        return previous;
    }

    // Sensor degrees increase in the opposite direction to Surface rotations.
    let closest = (4 - ((angle + 45) / 90)) % 4;
    if distance_from(angle, closest) <= enter_degrees {
        closest
    } else {
        NONE
    }
}

#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_io_github_likehimmel_rotationbubble_RotationCore_detectRotation(
    _env: *mut core::ffi::c_void,
    _class: *mut core::ffi::c_void,
    angle: i32,
    previous: i32,
    sensitivity: i32,
) -> i32 {
    detect_rotation(angle, previous, sensitivity)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_sensor_angles_to_surface_rotations() {
        for (angle, rotation) in [(0, 0), (90, 3), (180, 2), (270, 1), (359, 0)] {
            assert_eq!(detect_rotation(angle, NONE, 1), rotation);
        }
    }

    #[test]
    fn keeps_previous_rotation_through_small_movements() {
        assert_eq!(detect_rotation(25, NONE, 1), NONE);
        assert_eq!(detect_rotation(35, 0, 1), 0);
        assert_eq!(detect_rotation(36, 0, 1), NONE);
        assert_eq!(detect_rotation(325, 0, 1), 0);
        assert_eq!(detect_rotation(66, 0, 1), 3);
    }

    #[test]
    fn rejects_unknown_and_invalid_angles() {
        for angle in [-1, 360, i32::MIN, i32::MAX] {
            assert_eq!(detect_rotation(angle, 0, 1), NONE);
        }
    }

    #[test]
    fn sensitivity_changes_when_a_suggestion_appears() {
        assert_eq!(detect_rotation(24, NONE, 0), NONE);
        assert_eq!(detect_rotation(24, NONE, 1), 0);
        assert_eq!(detect_rotation(30, NONE, 2), 0);
        assert_eq!(detect_rotation(42, 0, 2), 0);
        assert_eq!(detect_rotation(43, 0, 2), NONE);
    }
}
#[cfg(all(target_os = "android", not(test)))]
#[panic_handler]
fn panic(_info: &core::panic::PanicInfo<'_>) -> ! {
    // Stop immediately on an unrecoverable error without pulling in a C runtime.
    unsafe {
        #[cfg(target_arch = "aarch64")]
        core::arch::asm!("brk #0", options(noreturn));
        #[cfg(target_arch = "arm")]
        core::arch::asm!("udf #0", options(noreturn));
        #[cfg(target_arch = "x86_64")]
        core::arch::asm!("ud2", options(noreturn));
    }
}

