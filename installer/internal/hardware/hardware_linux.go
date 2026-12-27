//go:build !windows

package hardware

import "os"

func detectRAMMB() int {
	data, err := os.ReadFile("/proc/meminfo")
	if err != nil {
		return 0
	}
	return ParseProcMeminfo(string(data))
}
