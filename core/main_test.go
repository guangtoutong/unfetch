package main

import (
	"runtime"
	"testing"
)

func TestSandboxContainerPathResolution(t *testing.T) {
	if runtime.GOOS != "darwin" {
		t.Skip("darwin-only sandbox path behavior")
	}

	got := stripSandboxContainer("/Users/spar/Library/Containers/app.unfetch.client/Data")
	if got != "/Users/spar" {
		t.Fatalf("stripSandboxContainer() = %q, want %q", got, "/Users/spar")
	}

	if got2 := stripSandboxContainer("/Users/spar"); got2 != "/Users/spar" {
		t.Fatalf("stripSandboxContainer(non-container) = %q, want %q", got2, "/Users/spar")
	}

	if !isSandboxContainerPath("/Users/spar/Library/Containers/app.unfetch.client/Data/Downloads") {
		t.Fatalf("expected sandbox container path to be detected")
	}
	if isSandboxContainerPath("/Users/spar/Downloads") {
		t.Fatalf("did not expect real Downloads path to be flagged as container path")
	}
}
