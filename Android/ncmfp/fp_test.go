package ncmfp

import (
	"encoding/binary"
	"math"
	"testing"
)

func sinePCM16(rate int, seconds float64, hz float64) []byte {
	n := int(float64(rate) * seconds)
	pcm := make([]byte, n*2)
	for i := 0; i < n; i++ {
		s := math.Sin(2 * math.Pi * hz * float64(i) / float64(rate))
		v := int16(s * 12000)
		binary.LittleEndian.PutUint16(pcm[i*2:], uint16(v))
	}
	return pcm
}

func TestFromPCM16SimulatedTone(t *testing.T) {
	pcm := sinePCM16(48000, 6, 440)
	fp, err := FromPCM16(pcm, 48000, 6)
	if err != nil {
		t.Fatal(err)
	}
	if fp.AudioFP == "" {
		t.Fatal("empty fingerprint")
	}
	if fp.Duration != 6 {
		t.Fatalf("duration = %d, want 6", fp.Duration)
	}
}

func TestFromPCM16ShortHumBucket(t *testing.T) {
	pcm := sinePCM16(16000, 2.4, 523.25)
	fp, err := FromPCM16(pcm, 16000, 2.4)
	if err != nil {
		t.Fatal(err)
	}
	if fp.Duration != 2 && fp.Duration != 3 {
		t.Fatalf("duration = %d, want 2 or 3", fp.Duration)
	}
}

func TestFromPCM16TooShort(t *testing.T) {
	pcm := sinePCM16(48000, 0.4, 440)
	if _, err := FromPCM16(pcm, 48000, 0); err == nil {
		t.Fatal("expected short audio to fail")
	}
}
