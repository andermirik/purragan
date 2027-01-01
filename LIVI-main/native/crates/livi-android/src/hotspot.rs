// SPDX-FileCopyrightText: 2025-2026 Lasse Heitgres
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms: see NOTICE

use std::time::{Duration, Instant};

use jni::objects::{JClass, JObjectArray, JString};
use jni::sys::jint;
use jni::{EnvUnowned, JValue, jni_sig, jni_str};
use livi_helper::wireless::{ApGranted, ApRequest};

const LINK_LOCAL_POLL: Duration = Duration::from_millis(500);
const LINK_LOCAL_WAIT: Duration = Duration::from_secs(15);

pub fn open(request: &ApRequest) -> Result<ApGranted, String> {
    let granted = crate::activity::with(|env, activity| {
        let ssid = env.new_string(&request.ssid)?;
        let passphrase = env.new_string(&request.passphrase)?;
        let granted = env
            .call_method(
                activity,
                jni_str!("hotspot"),
                jni_sig!("(Ljava/lang/String;Ljava/lang/String;I)[Ljava/lang/String;"),
                &[
                    JValue::Object(&ssid),
                    JValue::Object(&passphrase),
                    JValue::Int(jint::try_from(request.frequency).unwrap_or_default()),
                ],
            )?
            .l()?;
        let granted = JObjectArray::<JString>::cast_local(env, granted)?;
        if granted.is_null() {
            return Ok(None);
        }
        let mut fields = Vec::new();
        for i in 0..granted.len(env)? {
            fields.push(granted.get_element(env, i)?.try_to_string(env)?);
        }
        Ok(Some(fields))
    })
    .map_err(|e| format!("Wi-Fi: {e}"))?
    .ok_or_else(|| format!("Android opened no access point {}", request.ssid))?;
    let mut granted = granted;
    let security = match granted.len() {
        4 => livi_wifi::Security::Wpa2,
        5 if granted.last().is_some_and(|s| s == "wpa2-wpa3") => {
            granted.pop();
            livi_wifi::Security::Wpa2Wpa3
        }
        count => return Err(format!("Android described its access point with {count} fields")),
    };
    let [iface, ssid, passphrase, frequency] =
        <[String; 4]>::try_from(granted).map_err(|_| "invalid Android network profile")?;
    // Android 9 can already carry CarPlay over the tether's private IPv4.
    // The wireless helper waits for IPv6 discovery independently in this case.
    if !livi_helper_stack::net::ipv4_of(&iface).is_some_and(|ip| ip.is_private()) {
        link_local(&iface);
    }
    let mut frequency = frequency.parse().unwrap_or_default();
    if frequency == 0 {
        match radio_frequency(&iface) {
            Ok(actual) => {
                frequency = actual;
                println!("[hotspot] {iface} driver frequency={frequency} MHz");
            }
            Err(error) => eprintln!("[hotspot] frequency query: {error}"),
        }
    }
    Ok(ApGranted {
        iface,
        ssid,
        passphrase,
        frequency,
        security,
    })
}

fn radio_frequency(iface: &str) -> Result<u32, String> {
    use std::os::fd::{AsRawFd, FromRawFd, OwnedFd};
    #[repr(C)]
    struct WirelessRequest {
        name: [u8; 16],
        data: [i32; 4],
    }
    if iface.is_empty() || iface.len() >= 16 || iface.as_bytes().contains(&0) {
        return Err("invalid interface name".into());
    }
    let mut request = WirelessRequest { name: [0; 16], data: [0; 4] };
    request.name[..iface.len()].copy_from_slice(iface.as_bytes());
    // SAFETY: socket returns a new descriptor, or -1 without ownership.
    let fd = unsafe { libc::socket(libc::AF_INET, libc::SOCK_DGRAM | libc::SOCK_CLOEXEC, 0) };
    if fd < 0 { return Err(std::io::Error::last_os_error().to_string()); }
    // SAFETY: fd is a newly created, valid descriptor owned only here.
    let fd = unsafe { OwnedFd::from_raw_fd(fd) };
    // SIOCGIWFREQ is the read-only wireless-extension frequency query. Its
    // iwreq ABI is a 16-byte name followed by a 16-byte aligned union.
    // SAFETY: request has that ABI and remains writable throughout ioctl.
    if unsafe { libc::ioctl(fd.as_raw_fd(), 0x8B05, &mut request) } < 0 {
        return Err(std::io::Error::last_os_error().to_string());
    }
    let mantissa = request.data[0];
    let exponent = i16::from_ne_bytes(request.data[1].to_ne_bytes()[..2].try_into().unwrap());
    let mhz = if exponent == 0 && (1..=177).contains(&mantissa) {
        livi_wifi::Channel::of_number(mantissa as u32).freq_mhz()
    } else {
        u64::try_from(mantissa).ok()
            .and_then(|m| 10u64.checked_pow(u32::try_from(exponent).ok()?).and_then(|n| m.checked_mul(n)))
            .and_then(|hz| u32::try_from(hz / 1_000_000).ok())
            .ok_or("invalid driver frequency")?
    };
    livi_wifi::Channel::of_freq(mhz).map(|_| mhz).ok_or_else(|| "unknown driver frequency".into())
}

pub fn close() {
    let closed = crate::activity::with(|env, activity| {
        env.call_method(activity, jni_str!("closeHotspot"), jni_sig!("()V"), &[])?;
        Ok(())
    });
    if let Err(e) = closed {
        eprintln!("[hotspot] {e}");
    }
}

fn link_local(iface: &str) {
    let start = Instant::now();
    while livi_helper_stack::net::wlan_link_local(iface).is_none() {
        if start.elapsed() >= LINK_LOCAL_WAIT {
            return;
        }
        std::thread::sleep(LINK_LOCAL_POLL);
    }
    if start.elapsed() >= LINK_LOCAL_POLL {
        println!(
            "[hotspot] {iface} got its link-local address after {:?}",
            start.elapsed()
        );
    }
}

#[unsafe(no_mangle)]
extern "system" fn Java_dev_fio_livi_LiviHotspot_stopped<'caller>(
    _env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    livi_helper::wireless::off_air();
}
