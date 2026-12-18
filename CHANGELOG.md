# Changelog

What changed in each OpenBridge release, newest first. The full notes of a release are in
`docs/releases/`.

## Unreleased

- **Maps for OpenVitals:** pick a region, and OpenBridge downloads its Mapsforge map and the elevation
  tiles it covers and hands them to OpenVitals, which has no internet access. Needs an OpenVitals
  with the map hand-off: its nightly builds, and its releases after 2.22.2. A region OpenVitals
  already has is offered again only when the mirror has a newer map, and an elevation tile it has
  is never downloaded twice. A large map says about how long it takes, and a country split into
  regions offers them, for someone who needs only part of it.

## 0.1.0 - 2026-12-17

- **Reading OpenVitals:** the first screen asks for each data group and shows what OpenVitals
  shares.
