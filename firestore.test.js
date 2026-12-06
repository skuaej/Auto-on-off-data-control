const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validDevicePayload(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    deviceName: "Pixel 8 Spare",
    modelName: "Google Pixel 8",
    receiverActive: true,
    wifiEnabled: true,
    mobileDataEnabled: true,
    airplaneModeOn: false,
    localHotspotActive: false,
    hotspotSsid: "",
    hotspotPassphrase: "",
    flashlightOn: false,
    ringerMode: "normal",
    mediaVolumePercent: 65,
    batteryLevel: 84,
    charging: false,
    networkType: "wifi",
    locationSharingEnabled: false,
    hasLocation: false,
    lastLatitude: 0.0,
    lastLongitude: 0.0,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validCommandPayload(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    targetDeviceId: "dev_target_1",
    targetDeviceName: "Pixel 8 Spare",
    senderDeviceId: "dev_sender_1",
    senderDeviceName: "Pixel 9 Main",
    commandType: "LOCAL_HOTSPOT_ON",
    payloadValue: 0,
    status: "pending",
    resultMessage: "",
    createdAt: now,
    updatedAt: now,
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

test("Unauthenticated users cannot read or write devices or commands", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_1")
      .set(validDevicePayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("commands").get()
  );
});

test("Owner can register, list, update telemetry, rename, and delete their own device", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const devicesCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("devices");

  // Empty subcollection list succeeds
  await assertSucceeds(devicesCol.get());

  // Create device (mirrors Kotlin create payload without @DocumentId `id`)
  await assertSucceeds(
    devicesCol.doc("dev_target_1").set(validDevicePayload(ALICE_UID))
  );

  // Rename device (Action 1)
  await assertSucceeds(
    devicesCol.doc("dev_target_1").update({
      deviceName: "Car Hotspot Phone",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Toggle receiverActive (Action 2)
  await assertSucceeds(
    devicesCol.doc("dev_target_1").update({
      receiverActive: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Telemetry sync (Action 3)
  await assertSucceeds(
    devicesCol.doc("dev_target_1").update({
      localHotspotActive: true,
      hotspotSsid: "AndroidShare_4821",
      hotspotPassphrase: "mint-signal-48",
      batteryLevel: 78,
      charging: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // List & get succeed
  await assertSucceeds(devicesCol.doc("dev_target_1").get());
  await assertSucceeds(devicesCol.get());

  // Delete succeeds
  await assertSucceeds(devicesCol.doc("dev_target_1").delete());
});

test("Rejects shadow fields, @DocumentId id field, invalid enums, future timestamps, and immutable field mutation on devices", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const devicesCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("devices");

  // Extra `id` field rejected
  await assertFails(
    devicesCol
      .doc("dev_bad_id")
      .set(validDevicePayload(ALICE_UID, { id: "dev_bad_id" }))
  );

  // Ghost shadow field rejected
  await assertFails(
    devicesCol
      .doc("dev_ghost")
      .set(validDevicePayload(ALICE_UID, { isAdmin: true }))
  );

  // Invalid ringerMode rejected
  await assertFails(
    devicesCol
      .doc("dev_bad_ringer")
      .set(validDevicePayload(ALICE_UID, { ringerMode: "LOUD" }))
  );

  // Out-of-range latitude rejected
  await assertFails(
    devicesCol
      .doc("dev_bad_lat")
      .set(validDevicePayload(ALICE_UID, { lastLatitude: 120.0 }))
  );

  // Tampered future timestamp rejected
  await assertFails(
    devicesCol
      .doc("dev_future")
      .set(
        validDevicePayload(ALICE_UID, {
          createdAt: new Date(Date.now() + 60000),
          updatedAt: new Date(Date.now() + 60000),
        })
      )
  );

  // Valid create, then reject mutating createdAt or userId
  await assertSucceeds(
    devicesCol.doc("dev_immut").set(validDevicePayload(ALICE_UID))
  );
  await assertFails(
    devicesCol.doc("dev_immut").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    devicesCol.doc("dev_immut").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user isolation: Bob cannot read, write, or delete Alice's devices or commands", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_target_1")
      .set(validDevicePayload(ALICE_UID));
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("commands")
      .doc("cmd_1")
      .set(validCommandPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_target_1")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_target_1")
      .update({ deviceName: "Hijacked", updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("commands")
      .doc("cmd_1")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("commands")
      .doc("cmd_hijack")
      .set(validCommandPayload(BOB_UID))
  );
});

test("Commands enforce target device existence, pending-only create, valid transitions, and terminal state locking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const devicesCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("devices");
  const commandsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("commands");

  // Orphan command rejected when target device does not exist
  await assertFails(
    commandsCol.doc("cmd_orphan").set(validCommandPayload(ALICE_UID))
  );

  // Register target device first
  await assertSucceeds(
    devicesCol.doc("dev_target_1").set(validDevicePayload(ALICE_UID))
  );

  // Command created with non-pending status rejected
  await assertFails(
    commandsCol
      .doc("cmd_bad_status")
      .set(validCommandPayload(ALICE_UID, { status: "executed" }))
  );

  // Valid pending command creation succeeds (including Airplane Mode settings panel)
  await assertSucceeds(
    commandsCol.doc("cmd_valid_1").set(validCommandPayload(ALICE_UID))
  );
  await assertSucceeds(
    commandsCol
      .doc("cmd_airplane_1")
      .set(
        validCommandPayload(ALICE_UID, {
          commandType: "OPEN_AIRPLANE_MODE_SETTINGS",
        })
      )
  );
  await assertSucceeds(
    commandsCol
      .doc("cmd_location_1")
      .set(
        validCommandPayload(ALICE_UID, {
          commandType: "REQUEST_LOCATION",
        })
      )
  );
  await assertSucceeds(
    commandsCol
      .doc("cmd_yt_open_1")
      .set(
        validCommandPayload(ALICE_UID, {
          commandType: "OPEN_YOUTUBE",
        })
      )
  );
  await assertSucceeds(
    commandsCol
      .doc("cmd_yt_stop_1")
      .set(
        validCommandPayload(ALICE_UID, {
          commandType: "STOP_YOUTUBE",
        })
      )
  );

  // Kotlin receiver query alignment: targetDeviceId + status == pending
  await assertSucceeds(
    commandsCol
      .where("targetDeviceId", "==", "dev_target_1")
      .where("status", "==", "pending")
      .get()
  );

  // Valid status transition pending -> executed
  await assertSucceeds(
    commandsCol.doc("cmd_valid_1").update({
      status: "executed",
      resultMessage: "Local hotspot active: AndroidShare_4821",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal state locking: once executed, cannot be updated again
  await assertFails(
    commandsCol.doc("cmd_valid_1").update({
      status: "failed",
      resultMessage: "Tampered after execution",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Delete completed command succeeds
  await assertSucceeds(commandsCol.doc("cmd_valid_1").delete());
});
