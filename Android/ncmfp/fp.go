// 把麦克风采到的 PCM16 交给网易听歌识曲那套纯 Go 指纹。
// 只算出 audioFP，匹配仍走应用自己的 /audio/match。
package ncmfp

import (
	"context"
	"encoding/binary"
	"errors"
	"math"

	ncm "github.com/XiaoMengXinX/NeteaseCloudMusic-Audio-Recognize-Reverse"
)

// Fingerprint 是要交给 /audio/match 的指纹和时长档。
type Fingerprint struct {
	AudioFP  string
	Duration int
}

// FromPCM16 从小端单声道 PCM16 计算指纹。
// seconds <= 0 时用整段录音，并收成接口接受的时长档。
func FromPCM16(pcm []byte, sampleRate int, seconds float64) (*Fingerprint, error) {
	if sampleRate <= 0 {
		return nil, errors.New("invalid sample rate")
	}
	if len(pcm) < 4 {
		return nil, errors.New("audio too short")
	}
	n := len(pcm) / 2
	samples := make([]float32, n)
	for i := 0; i < n; i++ {
		v := int16(binary.LittleEndian.Uint16(pcm[i*2 : i*2+2]))
		samples[i] = float32(v) / 32768
	}
	if math.IsNaN(seconds) || math.IsInf(seconds, 0) {
		seconds = 0
	}
	fp, info, err := ncm.FingerprintAdaptive(context.Background(), samples, sampleRate, 0, seconds)
	if err != nil {
		return nil, err
	}
	return &Fingerprint{AudioFP: fp, Duration: info.Duration}, nil
}
