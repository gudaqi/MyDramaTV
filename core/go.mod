module mydramatv/core

go 1.24

require (
	github.com/andybalholm/brotli v1.3.0
	github.com/beilunyang/openhongguo v0.4.1
	golang.org/x/net v0.40.0
	golang.org/x/text v0.25.0
)

// 使用 MyDouyin 维护的 openhongguo 修复分支，保持对红果短剧最新签名协议的兼容
replace github.com/beilunyang/openhongguo => github.com/margbug01/openhongguo v0.4.2-0.20261203031615-37a904767800
