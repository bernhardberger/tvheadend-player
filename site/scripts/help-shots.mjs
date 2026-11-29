// Refreshes the manual's screenshots in public/help-shots/ from the app's capture lane.
// They aren't regenerated on every build, since that needs the Android build. After a UI change, run
//   ./gradlew :app:testPlayDebugUnitTest -Ptvhplayer.captureTests=only --tests '*OnboardingLayoutEvidenceTest' --tests '*SettingsVisualEvidenceTest'
// from the repo root, then `npm run help-shots` here, and commit the WebP files.
import { mkdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const outputs = new URL('../../app/build/outputs/', import.meta.url);
const out = new URL('../public/help-shots/', import.meta.url);

// footer: the capture shows the build's version line along the bottom edge; cut it off.
const shots = [
  { from: 'onboarding-captures/server.png', to: 'get-started-server', footer: true },
  { from: 'onboarding-captures/account.png', to: 'get-started-account', footer: true },
  // SettingsVisualEvidenceTest's presentation shot: the Playback page over fixture art.
  { from: 'presentation/settings.png', to: 'settings-playback' },
];

await mkdir(out, { recursive: true });
for (const shot of shots) {
  const file = fileURLToPath(new URL(shot.from, outputs));
  const { width, height } = await sharp(file).metadata();
  let image = sharp(file);
  if (shot.footer) image = image.extract({ left: 0, top: 0, width, height: Math.round(height * 0.9) });
  await image.webp({ quality: 82 }).toFile(fileURLToPath(new URL(`${shot.to}.webp`, out)));
  console.log(`help-shots: ${shot.to}.webp from ${shot.from}`);
}
