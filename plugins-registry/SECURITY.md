# Security policy

This repository decides which plugins Trackhop offers. How that is protected, and where it is not:
[docs/security-model.md](docs/security-model.md).

## Reporting a problem

Use GitHub's private reporting on this repository (*Security → Report a vulnerability*), not a public issue. Say what
you found and how to repeat it. You will get an answer as soon as possible.

## What counts

- A listed plugin that collects data about people, answers something harmful, or is not what its manifest says.
- A way to get past the checks: a manifest the tools accept and Trackhop reads differently, an address that is not
  what it looks like, text that misleads.
- Anything that could publish a list the maintainer did not approve: the workflows, the signature, the signing key.
- A signing key or a token committed by mistake, here or in a plugin's repository.

## What does not

- A plugin that is down or gives wrong songs: open an [issue](https://github.com/xlollx/trackhop-plugins/issues/new/choose).
- A problem in the Trackhop app, Desktop or Docker: report it to
  [Trackhop](https://github.com/xlollx/Trackhop/security/advisories/new).
