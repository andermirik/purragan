// SPDX-License-Identifier: GPL-3.0-or-later
//! One explicit Wi-Fi information request on the current authenticated CarPlay tunnel.
use std::sync::{Mutex, atomic::{AtomicBool, Ordering}, mpsc};
use std::time::{Duration, Instant};
use tokio::sync::mpsc as channel;
use iap2_csm::{CsmMessage, frame_header, split_params};
use iap2_csm::messages::identification::IdentificationInformation;
use iap2_csm::messages::wifi::{RequestWiFiInformation, WiFiInformation};

static ENABLED: AtomicBool = AtomicBool::new(false);
// Invalidate the previous tunnel before the replacement even starts identification.
static CURRENT: Mutex<(i64, Option<channel::Sender<Request>>)> = Mutex::new((0, None));

pub(crate) fn new_tunnel() -> i64 {
    let mut current = CURRENT.lock().unwrap();
    current.0 += 1;
    current.1 = None;
    current.0
}

pub fn session() -> i64 {
    CURRENT.lock().unwrap().0
}

pub fn enable(enabled: bool) {
    ENABLED.store(enabled, Ordering::Release);
}

pub(crate) fn enabled() -> bool {
    ENABLED.load(Ordering::Acquire)
}

pub(crate) fn advertise(id: &mut IdentificationInformation) {
    id.messages_sent_by_accessory.extend(RequestWiFiInformation::MSG_ID.to_be_bytes());
    id.messages_received_from_accessory.extend(WiFiInformation::MSG_ID.to_be_bytes());
}

struct Request {
    deadline: Instant,
    reply: mpsc::Sender<i32>,
}

// Called only on a Java worker. Never wait for a future connection.
pub fn request(tunnel: i64) -> i32 {
    let (reply, result) = mpsc::channel();
    let wait = Duration::from_secs(20);
    {
        let current = CURRENT.lock().unwrap();
        if current.0 != tunnel { return -3; }
        let Some(tx) = current.1.as_ref().filter(|tx| enabled() && !tx.is_closed()) else {
            return -1;
        };
        if tx.try_send(Request { deadline: Instant::now()+wait, reply }).is_err() {
            return -2;
        }
    }
    match result.recv_timeout(wait) {
        Ok(status) if session() == tunnel => status,
        Ok(_) => -3,
        Err(mpsc::RecvTimeoutError::Disconnected) => -3,
        Err(mpsc::RecvTimeoutError::Timeout) => -4,
    }
}

pub(crate) struct Probe {
    tunnel: i64,
    rx: channel::Receiver<Request>,
    pending: Option<mpsc::Sender<i32>>,
}

impl Probe {
    pub fn attach(tunnel: i64) -> Option<Self> {
        let mut current = CURRENT.lock().unwrap();
        if current.0 != tunnel { return None; }
        let (tx, rx) = channel::channel(1);
        current.1 = Some(tx);
        Some(Self { tunnel, rx, pending: None })
    }

    pub async fn next(probe: &mut Option<Self>) {
        if let Some(probe) = probe {
            while let Some(req) = probe.rx.recv().await {
                // There is no request ID on the wire. A late reply must drain before retry.
                if probe.pending.is_some() {
                    let _ = req.reply.send(-2);
                } else if enabled() && session() == probe.tunnel && Instant::now() < req.deadline {
                    probe.pending = Some(req.reply);
                    return;
                }
            }
            probe.pending.take();
        }
        std::future::pending().await
    }

    pub fn finish(&mut self, status: i32) {
        if let Some(reply) = self.pending.take() {
            let _ = reply.send(status);
        }
    }
}

// Read only parameter 0. Never decode the SSID or passphrase, even on success.
pub(crate) fn status(frame: &[u8]) -> i32 {
    let Ok((WiFiInformation::MSG_ID, payload)) = frame_header(frame) else { return -5 };
    let params = split_params(payload);
    if payload.len()+6 != frame.len() || params.iter().map(|(_, p)| 4+p.len()).sum::<usize>() != payload.len() {
        return -5;
    }
    let mut values = params.iter().filter(|(id, _)| *id == 0).map(|p| p.1);
    match (values.next(), values.next()) {
        (Some([value]), None) => i32::from(*value),
        _ => -5,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iap2_csm::messages::wifi::WiFiRequestStatus;

    #[test]
    fn only_a_single_well_formed_status_is_accepted() {
        let mut frame = WiFiInformation {
            status: WiFiRequestStatus::NetworkInformationUnavailable,
            ssid: None, passphrase: None,
        }.encode();
        assert_eq!(status(&frame), 2);
        frame.extend([0,5,0,0,1]);
        frame[3] = frame.len() as u8;
        assert_eq!(status(&frame), -5);
        frame.pop();
        frame[3] = frame.len() as u8;
        assert_eq!(status(&frame), -5);
        assert_eq!(status(&RequestWiFiInformation {}.encode()), -5);
    }
}
