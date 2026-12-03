package media

import "encoding/binary"

// 红果短剧的 HEVC 编码流有时会在 hvcC/VPS/SPS 中声明 Level 6.2（8K 级别），
// 而实际分辨率最高仅 1080p，部分解码器看到 6.2 会拒绝硬件解码。
// 将不超过 1080p 像素数的 HEVC 流等级下调为 Level 5.1，可确保各型号手机顺畅硬解。
const (
	hevcLevel51         = 153 // Level 5.1 对应的 general_level_idc
	hevcLevel4MaxLumaPs = 2228224
)

// lowerHEVCLevel 将 w×h 不超过 1080p 且声明等级高于 Level 5.1 的 HEVC 配置盒及其中的 VPS/SPS 降级为 Level 5.1。
// 参数：
//   - cfg: hvcC 盒子的负载字节切片（就地修改）
//   - w: 视频画面宽度（像素）
//   - h: 视频画面高度（像素）
func lowerHEVCLevel(cfg []byte, w, h int) {
	if len(cfg) < 23 || cfg[12] <= hevcLevel51 || w <= 0 || h <= 0 || w*h > hevcLevel4MaxLumaPs {
		return
	}
	cfg[12] = hevcLevel51
	p := 23
	for range cfg[22] {
		if p+3 > len(cfg) {
			return
		}
		typ := cfg[p] & 0x3f
		n := int(binary.BigEndian.Uint16(cfg[p+1:]))
		p += 3
		for range n {
			if p+2 > len(cfg) {
				return
			}
			size := int(binary.BigEndian.Uint16(cfg[p:]))
			p += 2
			if p+size > len(cfg) {
				return
			}
			lowerNALLevel(cfg[p:p+size], typ)
			p += size
		}
	}
}

// lowerNALLevel 将 VPS (type 32) 或 SPS (type 33) NAL 单元中的 general_level_idc 降级至 Level 5.1。
// 参数：
//   - nal: 单个 NAL 单元字节切片（就地修改）
//   - typ: NAL 单元类型编号
func lowerNALLevel(nal []byte, typ byte) {
	var at int
	switch typ {
	case 32: // VPS
		at = 2 + 4 + 11
	case 33: // SPS
		at = 2 + 1 + 11
	default:
		return
	}
	if i := rbspByte(nal, at); i >= 0 && nal[i] > hevcLevel51 {
		nal[i] = hevcLevel51
	}
}

// rbspByte 在跳过防竞争字节（00 00 03 中的 03）后，返回第 n 个 RBSP 字节在原始 NAL 中的下标；越界返回 -1。
// 参数：
//   - nal: 原始 NAL 字节切片
//   - n: 目标 RBSP 字节序号
//
// 返回值：
//   - int: 对应原始切片中的字节下标，找不到则返回 -1
func rbspByte(nal []byte, n int) int {
	zeros := 0
	for i, b := range nal {
		if zeros >= 2 && b == 3 {
			zeros = 0
			continue
		}
		if n == 0 {
			return i
		}
		n--
		if b == 0 {
			zeros++
		} else {
			zeros = 0
		}
	}
	return -1
}
