package main

import (
	"context"
	"crypto/aes"
	"crypto/cipher"
	"os"
	"os/exec"
	"testing"
)

func TestMailbox(t *testing.T) {
	p := pairSession{id: "demo", key: make([]byte, 32)}
	b, _ := aes.NewCipher(p.key)
	g, _ := cipher.NewGCM(b)
	nonce := make([]byte, 12)
	data := g.Seal(nonce, nonce, []byte("fake-ticket"), []byte(p.id))
	if got, e := p.open(data); e != nil || got != "fake-ticket" {
		t.Fatal("decode failed")
	}
	p.id = "another"
	if _, e := p.open(data); e == nil {
		t.Fatal("wrong session")
	}
	p.id = "demo"
	data[14] ^= 1
	if _, e := p.open(data); e == nil {
		t.Fatal("tampering")
	}
}
func TestAndroidRelay(t *testing.T) {
	cp := os.Getenv("TDRIVE_PAIR_TEST_CLASSPATH")
	if cp == "" {
		t.Skip("opt-in live relay interoperability test")
	}
	a := App{ctx: context.Background()}
	session, e := a.PairStart()
	if e != nil {
		t.Fatal(e)
	}
	cmd := exec.Command("java", "-cp", cp, "cn.qaiu.pocketdrive.SendTest", str(session, "qr"))
	if out, e := cmd.CombinedOutput(); e != nil {
		t.Fatal(string(out), e)
	}
	data, e := a.pair.call(a.ctx, "take")
	if e != nil {
		t.Fatal(e)
	}
	if got, e := a.pair.open(data); e != nil || got != "test-only-ticket" {
		t.Fatal("JCA/Go round trip failed", e)
	}
	if _, e = a.pair.call(a.ctx, "take"); e == nil {
		t.Fatal("accepted replay")
	}
}
