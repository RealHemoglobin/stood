package main

import (
	"fmt"
	"os"

	"github.com/RealHemoglobin/stood/installer/internal/config"
	"github.com/RealHemoglobin/stood/installer/internal/ui"
)

func main() {
	cfg, err := config.Load(os.Args[1:], os.Getenv)
	if err != nil {
		fmt.Fprintf(os.Stderr, "Error: %v\n", err)
		os.Exit(2)
	}
	ui.Run(cfg)
}
