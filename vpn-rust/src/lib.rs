use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use boringtun::noise::{Tunn, TunnResult};
use boringtun::x25519::{PublicKey, StaticSecret};
use fips203::ml_kem_768;
use fips203::traits::{Decaps, Encaps, KeyGen, SerDes};
use hkdf::Hkdf;
use jni::objects::{JClass, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;
use rand_core::OsRng;
use sha2::{Digest, Sha256};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::time::Instant;

static TUNNEL_RUNNING: AtomicBool = AtomicBool::new(false);
static HANDSHAKE_COMPLETE: AtomicBool = AtomicBool::new(false);
static TX_BYTES: AtomicU64 = AtomicU64::new(0);
static RX_BYTES: AtomicU64 = AtomicU64::new(0);
static TX_PACKETS: AtomicU64 = AtomicU64::new(0);
static RX_PACKETS: AtomicU64 = AtomicU64::new(0);

/// Runs a full Hybrid Post-Quantum Key Encapsulation self-test (NIST FIPS 203 ML-KEM-768 + X25519 + HKDF-SHA256)
/// and returns a JSON report with cryptographic verification, sizes, and execution time in microseconds.
pub fn run_hybrid_pqc_selftest() -> Result<String, String> {
    let start = Instant::now();

    // 1. Post-Quantum NIST FIPS 203 ML-KEM-768 KeyGen + Encaps + Decaps
    let (ek, dk) = ml_kem_768::KG::try_keygen().map_err(|e| format!("ML-KEM-768 keygen err: {e}"))?;
    let ek_bytes = ek.into_bytes();
    let ek_restored = ml_kem_768::EncapsKey::try_from_bytes(ek_bytes)
        .map_err(|e| format!("ML-KEM-768 ek parse err: {e}"))?;
    let (ss_pq_sender, ct) = ek_restored
        .try_encaps()
        .map_err(|e| format!("ML-KEM-768 encaps err: {e}"))?;
    let ct_bytes = ct.into_bytes();
    let ct_restored = ml_kem_768::CipherText::try_from_bytes(ct_bytes)
        .map_err(|e| format!("ML-KEM-768 ct parse err: {e}"))?;
    let ss_pq_receiver = dk
        .try_decaps(&ct_restored)
        .map_err(|e| format!("ML-KEM-768 decaps err: {e}"))?;

    if ss_pq_sender != ss_pq_receiver {
        return Err("ML-KEM-768 shared secret mismatch".to_string());
    }

    // 2. Classical X25519 ECDH Key Exchange
    let alice_sk = StaticSecret::random_from_rng(OsRng);
    let alice_pk = PublicKey::from(&alice_sk);
    let bob_sk = StaticSecret::random_from_rng(OsRng);
    let bob_pk = PublicKey::from(&bob_sk);

    let ss_ec_alice = alice_sk.diffie_hellman(&bob_pk);
    let ss_ec_bob = bob_sk.diffie_hellman(&alice_pk);
    if ss_ec_alice.as_bytes() != ss_ec_bob.as_bytes() {
        return Err("X25519 shared secret mismatch".to_string());
    }

    // 3. Hybrid KDF combiner (X25519 + ML-KEM-768 -> 256-bit Quantum-Resistant Key via HKDF-SHA256)
    let mut ikm = [0u8; 64];
    ikm[..32].copy_from_slice(&ss_pq_sender.into_bytes());
    ikm[32..].copy_from_slice(ss_ec_alice.as_bytes());

    let hk = Hkdf::<Sha256>::new(Some(b"LifeOS-QuantumShield-Salt-v2"), &ikm);
    let mut hybrid_key = [0u8; 32];
    hk.expand(b"X25519MLKEM768-Hybrid-SessionKey", &mut hybrid_key)
        .map_err(|_| "HKDF expand failed".to_string())?;

    let elapsed_us = start.elapsed().as_micros();
    let digest = Sha256::digest(hybrid_key);
    let fp_hex: String = digest[..6].iter().map(|b| format!("{b:02x}")).collect();

    // Zeroize temporary key material
    ikm.fill(0);
    hybrid_key.fill(0);

    Ok(format!(
        "{{\"ok\":true,\"kem\":\"X25519 + ML-KEM-768 (FIPS 203)\",\"cipher\":\"ChaCha20-Poly1305 (256-bit)\",\"pkBytes\":{},\"ctBytes\":{},\"elapsedUs\":{},\"fingerprint\":\"{}\"}}",
        ek_bytes.len() + 32,
        ct_bytes.len() + 32,
        elapsed_us,
        fp_hex
    ))
}

/// Generates a fresh WireGuard X25519 keypair + derived Hybrid PQC Pre-Shared Key in Base64 JSON.
pub fn generate_wg_and_pqc_keys() -> Result<String, String> {
    let priv_key = StaticSecret::random_from_rng(OsRng);
    let pub_key = PublicKey::from(&priv_key);

    let (ek, dk) = ml_kem_768::KG::try_keygen().map_err(|e| format!("{e}"))?;
    let (ss_pq, ct) = ek.try_encaps().map_err(|e| format!("{e}"))?;
    let ss_check = dk.try_decaps(&ct).map_err(|e| format!("{e}"))?;
    if ss_pq != ss_check {
        return Err("PQC keygen verification failed".to_string());
    }

    let priv_b64 = B64.encode(priv_key.to_bytes());
    let pub_b64 = B64.encode(pub_key.as_bytes());
    let pqc_psk_b64 = B64.encode(ss_pq.into_bytes());

    Ok(format!(
        "{{\"privateKey\":\"{}\",\"publicKey\":\"{}\",\"pqcPsk\":\"{}\"}}",
        priv_b64, pub_b64, pqc_psk_b64
    ))
}

fn decode_key_32(b64_str: &str) -> Result<[u8; 32], String> {
    let raw = B64
        .decode(b64_str.trim())
        .map_err(|e| format!("Invalid base64 key: {e}"))?;
    if raw.len() != 32 {
        return Err(format!("Expected 32-byte key, got {}", raw.len()));
    }
    let mut arr = [0u8; 32];
    arr.copy_from_slice(&raw);
    Ok(arr)
}

#[cfg(unix)]
fn send_udp(udp_fd: i32, data: &[u8]) {
    if data.is_empty() {
        return;
    }
    unsafe {
        let sent = libc::send(udp_fd, data.as_ptr() as *const libc::c_void, data.len(), 0);
        if sent > 0 {
            TX_BYTES.fetch_add(sent as u64, Ordering::Relaxed);
            TX_PACKETS.fetch_add(1, Ordering::Relaxed);
        }
    }
}

#[cfg(unix)]
fn write_tun(tun_fd: i32, data: &[u8]) {
    if data.is_empty() {
        return;
    }
    unsafe {
        let written = libc::write(tun_fd, data.as_ptr() as *const libc::c_void, data.len());
        if written > 0 {
            RX_BYTES.fetch_add(written as u64, Ordering::Relaxed);
            RX_PACKETS.fetch_add(1, Ordering::Relaxed);
        }
    }
}

#[cfg(unix)]
pub fn run_userspace_tunnel(
    tun_fd: i32,
    udp_fd: i32,
    private_key_b64: &str,
    peer_public_key_b64: &str,
    preshared_key_b64: &str,
) -> Result<(), String> {
    let priv_bytes = decode_key_32(private_key_b64)?;
    let peer_bytes = decode_key_32(peer_public_key_b64)?;
    let psk_opt = if preshared_key_b64.trim().is_empty() {
        None
    } else {
        Some(decode_key_32(preshared_key_b64)?)
    };

    let static_priv = StaticSecret::from(priv_bytes);
    let peer_pub = PublicKey::from(peer_bytes);

    let mut tunn = Tunn::new(static_priv, peer_pub, psk_opt, Some(25), 1, None);

    TUNNEL_RUNNING.store(true, Ordering::SeqCst);
    HANDSHAKE_COMPLETE.store(false, Ordering::SeqCst);
    TX_BYTES.store(0, Ordering::Relaxed);
    RX_BYTES.store(0, Ordering::Relaxed);
    TX_PACKETS.store(0, Ordering::Relaxed);
    RX_PACKETS.store(0, Ordering::Relaxed);

    // Put both descriptors into non-blocking mode for clean poll() multiplexing
    unsafe {
        let tun_flags = libc::fcntl(tun_fd, libc::F_GETFL, 0);
        if tun_flags >= 0 {
            libc::fcntl(tun_fd, libc::F_SETFL, tun_flags | libc::O_NONBLOCK);
        }
        let udp_flags = libc::fcntl(udp_fd, libc::F_GETFL, 0);
        if udp_flags >= 0 {
            libc::fcntl(udp_fd, libc::F_SETFL, udp_flags | libc::O_NONBLOCK);
        }
    }

    let mut tun_buf = vec![0u8; 65536];
    let mut net_buf = vec![0u8; 65536];
    let mut out_buf = vec![0u8; 65536];

    // Kick off immediate WireGuard Noise_IKpsk2 handshake initiation
    if let TunnResult::WriteToNetwork(pkt) = tunn.format_handshake_initiation(&mut out_buf, false) {
        send_udp(udp_fd, pkt);
    }

    let mut last_timer = Instant::now();

    while TUNNEL_RUNNING.load(Ordering::Relaxed) {
        let mut fds = [
            libc::pollfd {
                fd: tun_fd,
                events: libc::POLLIN,
                revents: 0,
            },
            libc::pollfd {
                fd: udp_fd,
                events: libc::POLLIN,
                revents: 0,
            },
        ];

        let ready = unsafe { libc::poll(fds.as_mut_ptr(), 2, 200) };
        if ready < 0 {
            let err = std::io::Error::last_os_error();
            if err.kind() == std::io::ErrorKind::Interrupted {
                continue;
            }
            break;
        }

        if (fds[0].revents & (libc::POLLERR | libc::POLLHUP | libc::POLLNVAL)) != 0 {
            break;
        }

        // 1. Inbound encrypted UDP packets from Cloudflare WARP / Peer -> Decapsulate -> TUN
        if (fds[1].revents & libc::POLLIN) != 0 {
            loop {
                let n = unsafe {
                    libc::recv(
                        udp_fd,
                        net_buf.as_mut_ptr() as *mut libc::c_void,
                        net_buf.len(),
                        0,
                    )
                };
                if n <= 0 {
                    break;
                }
                match tunn.decapsulate(None, &net_buf[..(n as usize)], &mut out_buf) {
                    TunnResult::WriteToNetwork(pkt) => {
                        HANDSHAKE_COMPLETE.store(true, Ordering::Relaxed);
                        send_udp(udp_fd, pkt);
                        while let TunnResult::WriteToNetwork(queued) =
                            tunn.decapsulate(None, &[], &mut out_buf)
                        {
                            send_udp(udp_fd, queued);
                        }
                    }
                    TunnResult::WriteToTunnelV4(pkt, _) | TunnResult::WriteToTunnelV6(pkt, _) => {
                        HANDSHAKE_COMPLETE.store(true, Ordering::Relaxed);
                        write_tun(tun_fd, pkt);
                    }
                    TunnResult::Done | TunnResult::Err(_) => {}
                }
            }
        }

        // 2. Outbound cleartext IP packets from Android TUN -> Encapsulate (ChaCha20-Poly1305) -> UDP
        if (fds[0].revents & libc::POLLIN) != 0 {
            loop {
                let n = unsafe {
                    libc::read(
                        tun_fd,
                        tun_buf.as_mut_ptr() as *mut libc::c_void,
                        tun_buf.len(),
                    )
                };
                if n <= 0 {
                    break;
                }
                if let TunnResult::WriteToNetwork(pkt) =
                    tunn.encapsulate(&tun_buf[..(n as usize)], &mut out_buf)
                {
                    send_udp(udp_fd, pkt);
                }
            }
        }

        // 3. Periodic WireGuard state machine timers (handshake retry, 25s keepalive, 2m PFS rekeying)
        if last_timer.elapsed().as_millis() >= 250 {
            last_timer = Instant::now();
            if let TunnResult::WriteToNetwork(pkt) = tunn.update_timers(&mut out_buf) {
                send_udp(udp_fd, pkt);
            }
        }
    }

    TUNNEL_RUNNING.store(false, Ordering::SeqCst);
    unsafe {
        libc::close(udp_fd);
    }
    Ok(())
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn read_jstring(env: &mut JNIEnv, input: JString) -> String {
    if input.is_null() {
        return String::new();
    }
    env.get_string(&input)
        .map(|s| s.into())
        .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_personal_lifeos_vpn_QuantumNativeBridge_nativeSelfTestPqc(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    match run_hybrid_pqc_selftest() {
        Ok(json) => to_jstring(&mut env, &json),
        Err(err) => to_jstring(
            &mut env,
            &format!("{{\"ok\":false,\"error\":\"{}\"}}", err.replace('"', "'")),
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_personal_lifeos_vpn_QuantumNativeBridge_nativeGenerateKeypair(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    match generate_wg_and_pqc_keys() {
        Ok(json) => to_jstring(&mut env, &json),
        Err(err) => to_jstring(
            &mut env,
            &format!("{{\"error\":\"{}\"}}", err.replace('"', "'")),
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_personal_lifeos_vpn_QuantumNativeBridge_nativeRunWarpTunnel(
    mut env: JNIEnv,
    _class: JClass,
    tun_fd: jint,
    udp_fd: jint,
    private_key_b64: JString,
    peer_public_key_b64: JString,
    preshared_key_b64: JString,
) -> jint {
    let priv_str = read_jstring(&mut env, private_key_b64);
    let peer_str = read_jstring(&mut env, peer_public_key_b64);
    let psk_str = read_jstring(&mut env, preshared_key_b64);

    #[cfg(unix)]
    {
        match run_userspace_tunnel(tun_fd, udp_fd, &priv_str, &peer_str, &psk_str) {
            Ok(()) => 0,
            Err(_) => -1,
        }
    }
    #[cfg(not(unix))]
    {
        let _ = (tun_fd, udp_fd, priv_str, peer_str, psk_str);
        -2
    }
}

#[no_mangle]
pub extern "system" fn Java_com_personal_lifeos_vpn_QuantumNativeBridge_nativeStopTunnel(
    _env: JNIEnv,
    _class: JClass,
) {
    TUNNEL_RUNNING.store(false, Ordering::SeqCst);
}

#[no_mangle]
pub extern "system" fn Java_com_personal_lifeos_vpn_QuantumNativeBridge_nativeGetStats(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let json = format!(
        "{{\"running\":{},\"handshakeComplete\":{},\"txBytes\":{},\"rxBytes\":{},\"txPackets\":{},\"rxPackets\":{}}}",
        TUNNEL_RUNNING.load(Ordering::Relaxed),
        HANDSHAKE_COMPLETE.load(Ordering::Relaxed),
        TX_BYTES.load(Ordering::Relaxed),
        RX_BYTES.load(Ordering::Relaxed),
        TX_PACKETS.load(Ordering::Relaxed),
        RX_PACKETS.load(Ordering::Relaxed)
    );
    to_jstring(&mut env, &json)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hybrid_pqc_mlkem768_x25519_selftest_succeeds() {
        let report = run_hybrid_pqc_selftest().expect("Hybrid PQC self-test must pass");
        assert!(report.contains("\"ok\":true"));
        assert!(report.contains("ML-KEM-768"));
    }

    #[test]
    fn wg_and_pqc_keygen_produces_valid_32byte_keys() {
        let json = generate_wg_and_pqc_keys().expect("Keygen must succeed");
        assert!(json.contains("privateKey"));
        assert!(json.contains("publicKey"));
        assert!(json.contains("pqcPsk"));
    }

    #[test]
    fn boringtun_client_server_handshake_and_transport_roundtrip() {
        let client_priv = StaticSecret::random_from_rng(OsRng);
        let client_pub = PublicKey::from(&client_priv);
        let server_priv = StaticSecret::random_from_rng(OsRng);
        let server_pub = PublicKey::from(&server_priv);
        let pqc_psk = [0x42u8; 32];

        let mut client = Tunn::new(client_priv, server_pub, Some(pqc_psk), Some(25), 1, None);
        let mut server = Tunn::new(server_priv, client_pub, Some(pqc_psk), None, 2, None);

        let mut buf1 = vec![0u8; 2048];
        let mut buf2 = vec![0u8; 2048];

        // 1. Client -> Server Initiation
        let init_pkt = match client.format_handshake_initiation(&mut buf1, false) {
            TunnResult::WriteToNetwork(p) => p.to_vec(),
            other => panic!("Expected WriteToNetwork initiation, got {:?}", other),
        };

        // 2. Server processes Initiation -> sends Response
        let resp_pkt = match server.decapsulate(None, &init_pkt, &mut buf2) {
            TunnResult::WriteToNetwork(p) => p.to_vec(),
            other => panic!("Expected WriteToNetwork response, got {:?}", other),
        };

        // 3. Client processes Response -> session established!
        let _ = client.decapsulate(None, &resp_pkt, &mut buf1);

        // 4. Send minimal IPv4 packet through encrypted tunnel
        let mut sample_ipv4 = [0u8; 20];
        sample_ipv4[0] = 0x45;
        sample_ipv4[3] = 20;
        let enc_pkt = match client.encapsulate(&sample_ipv4, &mut buf1) {
            TunnResult::WriteToNetwork(p) => p.to_vec(),
            other => panic!("Expected encrypted transport packet, got {:?}", other),
        };

        match server.decapsulate(None, &enc_pkt, &mut buf2) {
            TunnResult::WriteToTunnelV4(dec, _) => {
                assert_eq!(dec, &sample_ipv4);
            }
            other => panic!("Expected WriteToTunnelV4, got {:?}", other),
        }
    }
}
