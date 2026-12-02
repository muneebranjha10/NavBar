# NavBar — Phase 1

Experimental LSPosed module for Samsung gesture navigation. Phase 1 changes the home indicator only; app launch/close and navigation input remain stock.

Targets the inspected SystemUI NavigationHandle and its Samsung two-layer GestureHintDrawable. Visual proportions are approximate iOS references (36.16% of short display dimension, 5/393 thickness, 8/393 bottom margin). Native contrast and visibility transitions retained. No independent idle-fade timer or launcher hooks in this version. Test portrait and landscape, keyboard, lock screen, gesture hints, quick switching and immersive mode before wider release. Disable module in LSPosed if SystemUI has problems.
