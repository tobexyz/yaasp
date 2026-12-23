# F-Droid

`de.yaacc.yaasp.yml` is a draft of the recipe for the F-Droid data repository (`fdroiddata`). It is **not submitted**. Before it is:

- an initial version exists and has run on a device (task 7 of the spec);
- a release tag `v0.1.0` exists (the owner pushes tags);
- a build of the unsigned release APK from a clean clone with `git submodule update --init` works (the CI job `app` does it);
- screenshots for `fastlane/metadata/android/*/images/phoneScreenshots/` are made on a device.

The metadata in `fastlane/metadata/android/` is read by F-Droid from this repository.
