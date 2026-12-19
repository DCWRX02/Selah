const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_selah_001";
const BOB_UID = "bob_selah_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validUserSettings(uid, ts) {
  return {
    userId: uid,
    displayName: "Alice",
    rotationHour: 7,
    rotationMinute: 30,
    translation: "NIV",
    currentFeelings: ["Hopeful", "Seeking clarity"],
    challenges: "Balancing work pressure and family rest",
    plans: "Starting a new leadership project next month",
    interests: ["Wisdom", "Peace", "Nature"],
    recentInteractions: "Encouraging talk with a close friend",
    calendarContextEnabled: false,
    autoRotateEnabled: true,
    showReflectionOnWallpaper: false,
    lastRotationDate: "2026-12-11",
    cycleInterval: "DAILY",
    fontStyle: "SERIF",
    autoFontStyle: true,
    fontScale: 1.0,
    textColorId: "WARM_IVORY",
    autoTextColor: true,
    contrastBacking: "SHADOW",
    verticalAlignment: "CENTER",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validPairing(uid, ts, overrides = {}) {
  return {
    userId: uid,
    combinationKey: "isaiah_41_10__golden_valley__golden_motes__dawn_gold",
    verseReference: "Isaiah 41:10",
    verseText: "So do not fear, for I am with you; do not be dismayed, for I am your God.",
    translation: "NIV",
    tailoredNote: "A steady reminder of presence as you step into a demanding new chapter.",
    contextSummary: "Seeking clarity · Leadership",
    sceneId: "GOLDEN_VALLEY",
    motionStyle: "GOLDEN_MOTES",
    paletteId: "DAWN_GOLD",
    favorite: false,
    active: true,
    scheduledDate: "2026-12-11",
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write user settings or daily pairings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validUserSettings(ALICE_UID, past))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("daily_pairings").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("daily_pairings")
      .doc("pair_1")
      .set(validPairing(ALICE_UID, past))
  );
});

test("Owner can create, read, and partially update UserSettings; rejects ghost fields & immutable mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validUserSettings(ALICE_UID, created))
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Partial update of schedule and context succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      rotationHour: 6,
      rotationMinute: 45,
      challenges: "Preparing for a major presentation",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field (shadow update)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject out-of-range rotationHour
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      rotationHour: 25,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      rotationHour: 8,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Partial update of cycling interval, Auto-Match toggles, and typography/layout styling succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      cycleInterval: "EVERY_3_HOURS",
      fontStyle: "SCRIPT",
      autoFontStyle: false,
      fontScale: 1.15,
      textColorId: "DEEP_NAVY",
      autoTextColor: false,
      contrastBacking: "SOFT_SCRIM",
      verticalAlignment: "BOTTOM",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Re-enabling Auto-Match toggles succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      autoFontStyle: true,
      autoTextColor: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject non-boolean autoFontStyle
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      autoFontStyle: "yes",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid cycleInterval enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      cycleInterval: "EVERY_5_MINUTES",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject out-of-range fontScale
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      fontScale: 2.5,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid verticalAlignment
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      verticalAlignment: "LEFT",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject listing /users root collection
  await assertFails(aliceDb.collection("users").get());
});

test("Owner can create, list, bookmark, activate, and delete DailyPairings; rejects invalid enums & key tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const pairingsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("daily_pairings");

  await assertSucceeds(pairingsCol.doc("pair_001").set(validPairing(ALICE_UID, created)));
  await assertSucceeds(
    pairingsCol
      .doc("pair_sky")
      .set(validPairing(ALICE_UID, created, { paletteId: "MORNING_SKY", combinationKey: "isaiah_41_10__sacred_horizon__morning_mist__morning_sky" }))
  );

  // Subcollection list query mirroring Kotlin repository
  await assertSucceeds(pairingsCol.orderBy("createdAt", "desc").get());

  // Toggle favorite succeeds
  await assertSucceeds(
    pairingsCol.doc("pair_001").update({
      favorite: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Mark inactive succeeds
  await assertSucceeds(
    pairingsCol.doc("pair_001").update({
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating combinationKey or verseText after creation
  await assertFails(
    pairingsCol.doc("pair_001").update({
      combinationKey: "tampered_key",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    pairingsCol.doc("pair_001").update({
      verseText: "Tampered text",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject @DocumentId 'id' field in create payload
  await assertFails(
    pairingsCol.doc("pair_002").set({
      id: "pair_002",
      ...validPairing(ALICE_UID, created),
    })
  );

  // Reject invalid sceneId / motionStyle / paletteId enums
  await assertFails(
    pairingsCol
      .doc("pair_003")
      .set(validPairing(ALICE_UID, created, { sceneId: "INVALID_SCENE" }))
  );
  await assertFails(
    pairingsCol
      .doc("pair_004")
      .set(validPairing(ALICE_UID, created, { motionStyle: "INVALID_MOTION" }))
  );
  await assertFails(
    pairingsCol
      .doc("pair_005")
      .set(validPairing(ALICE_UID, created, { paletteId: "INVALID_PALETTE" }))
  );

  // All 12 newly added Moving Canvas options succeed
  const expandedCombos = [
    { id: "pair_new_1", sceneId: "ALPINE_DUSK", motionStyle: "RISING_EMBERS", paletteId: "ROSE_DUSK" },
    { id: "pair_new_2", sceneId: "DESERT_CANYON", motionStyle: "GENTLE_SNOWFALL", paletteId: "AMBER_HEARTH" },
    { id: "pair_new_3", sceneId: "QUIET_PINES", motionStyle: "RAIN_STREAKS", paletteId: "SLATE_VIOLET" },
    { id: "pair_new_4", sceneId: "MOONLIT_RIDGE", motionStyle: "SUNBEAMS", paletteId: "PEWTER_MIST" },
  ];
  for (const combo of expandedCombos) {
    await assertSucceeds(
      pairingsCol.doc(combo.id).set(
        validPairing(ALICE_UID, created, {
          combinationKey: `isaiah_41_10__${combo.sceneId.toLowerCase()}__${combo.motionStyle.toLowerCase()}__${combo.paletteId.toLowerCase()}`,
          sceneId: combo.sceneId,
          motionStyle: combo.motionStyle,
          paletteId: combo.paletteId,
        })
      )
    );
  }

  // Delete own pairing succeeds
  await assertSucceeds(pairingsCol.doc("pair_001").delete());
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's settings and pairings", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validUserSettings(ALICE_UID, created));
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("daily_pairings")
      .doc("pair_alice")
      .set(validPairing(ALICE_UID, created));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      challenges: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("daily_pairings").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("daily_pairings")
      .doc("pair_alice")
      .update({
        favorite: true,
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("daily_pairings")
      .doc("pair_alice")
      .delete()
  );
});
