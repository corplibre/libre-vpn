// Userspace WireGuard peer for end-to-end testing (no root, no host interface).
package main

import (
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"log"
	"net/http"
	"net/netip"
	"os"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

func main() {
	srv, _ := ecdh.X25519().GenerateKey(rand.Reader)
	cli, _ := ecdh.X25519().GenerateKey(rand.Reader)
	tun, tnet, err := netstack.CreateNetTUN([]netip.Addr{netip.MustParseAddr("10.99.0.1")}, nil, 1280)
	if err != nil {
		log.Fatal(err)
	}
	dev := device.NewDevice(tun, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, ""))
	err = dev.IpcSet(fmt.Sprintf("private_key=%s\nlisten_port=51820\npublic_key=%s\nallowed_ip=10.99.0.2/32\nallowed_ip=10.99.0.3/32\n",
		hex.EncodeToString(srv.Bytes()), hex.EncodeToString(cli.PublicKey().Bytes())))
	if err != nil {
		log.Fatal(err)
	}
	if err = dev.Up(); err != nil {
		log.Fatal(err)
	}
	// Client configs for the emulator; the second one differs only in its address.
	for i, addr := range []string{"10.99.0.2/32", "10.99.0.3/32"} {
		c := fmt.Sprintf("[Interface]\nPrivateKey = %s\nAddress = %s\n\n[Peer]\nPublicKey = %s\nEndpoint = 10.0.2.2:51820\nAllowedIPs = 10.99.0.1/32\nPersistentKeepalive = 5\n",
			base64.StdEncoding.EncodeToString(cli.Bytes()), addr, base64.StdEncoding.EncodeToString(srv.PublicKey().Bytes()))
		os.WriteFile(fmt.Sprintf("client%d.conf", i+1), []byte(c), 0600)
	}
	l, err := tnet.ListenTCPAddrPort(netip.MustParseAddrPort("10.99.0.1:80"))
	if err != nil {
		log.Fatal(err)
	}
	log.Println("ready")
	log.Fatal(http.Serve(l, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		log.Println("request from", r.RemoteAddr)
		fmt.Fprintf(w, "hello over wireguard, %s\n", r.RemoteAddr)
	})))
}
