import bcrypt from 'bcryptjs';
import { Router } from 'express';
import { z } from 'zod';
import { AppError, notFound } from '../lib/errors';
import { prisma } from '../lib/prisma';
import { currentUser, requireAuth } from '../middleware/auth';
import { authLimiter } from '../middleware/rateLimit';
import { imageUpload, sniffImageMime } from '../middleware/upload';
import { parseBody } from '../middleware/validate';
import { BCRYPT_ROUNDS, issueSession, password } from './auth';

export const usersRouter = Router();
usersRouter.use(requireAuth);

async function loadMe(userId: string) {
  const user = await prisma.user.findUnique({
    where: { id: userId },
    include: { profile: true, notificationPreferences: true },
  });
  if (!user?.profile || !user.notificationPreferences) throw notFound('Pengguna');
  const { profile, notificationPreferences: n } = user;
  return {
    id: user.id,
    email: user.email,
    hasPassword: user.passwordHash !== null,
    displayName: profile.displayName,
    avatarUrl: profile.avatarUrl,
    language: profile.language,
    dietaryPreferences: profile.dietaryPreferences,
    allergies: profile.allergies,
    dislikedIngredients: profile.dislikedIngredients,
    notifications: {
      expiryEnabled: n.expiryEnabled,
      expiryDaysBefore: n.expiryDaysBefore,
      mealPlanEnabled: n.mealPlanEnabled,
    },
  };
}

usersRouter.get('/me', async (req, res) => {
  res.json(await loadMe(currentUser(req)));
});

usersRouter.put('/me', async (req, res) => {
  const userId = currentUser(req);
  const body = parseBody(
    z.object({
      displayName: z.string().trim().min(1).max(120).optional(),
      avatarUrl: z.string().url().max(500).nullable().optional(),
      language: z.enum(['id', 'en']).optional(),
    }),
    req,
  );
  await prisma.userProfile.update({ where: { userId }, data: body });
  res.json(await loadMe(userId));
});

const tagList = z.array(z.string().trim().min(1).max(80)).max(30);

usersRouter.put('/preferences', async (req, res) => {
  const userId = currentUser(req);
  const body = parseBody(
    z.object({
      dietaryPreferences: tagList.optional(),
      allergies: tagList.optional(),
      dislikedIngredients: tagList.optional(),
      notifications: z
        .object({
          expiryEnabled: z.boolean().optional(),
          expiryDaysBefore: z.number().int().min(1).max(14).optional(),
          mealPlanEnabled: z.boolean().optional(),
        })
        .optional(),
    }),
    req,
  );
  const { notifications, ...profile } = body;
  await prisma.$transaction([
    prisma.userProfile.update({ where: { userId }, data: profile }),
    prisma.notificationPreference.update({ where: { userId }, data: notifications ?? {} }),
  ]);
  res.json(await loadMe(userId));
});

const MAX_AVATAR_BYTES = 2 * 1024 * 1024;

usersRouter.post('/me/avatar', imageUpload, async (req, res) => {
  const userId = currentUser(req);
  const file = req.file;
  if (!file) throw new AppError(400, 'IMAGE_REQUIRED', 'Pilih foto terlebih dahulu.');
  if (file.size > MAX_AVATAR_BYTES) throw new AppError(413, 'IMAGE_TOO_LARGE', 'Ukuran foto profil maksimal 2 MB.');
  const mime = sniffImageMime(file.buffer);

  // A fresh id per upload lets clients cache each photo forever.
  await prisma.$transaction(async (tx) => {
    await tx.avatar.deleteMany({ where: { userId } });
    const created = await tx.avatar.create({ data: { userId, mime, data: new Uint8Array(file.buffer) } });
    await tx.userProfile.update({ where: { userId }, data: { avatarUrl: `/api/avatars/${created.id}` } });
  });
  res.status(201).json(await loadMe(userId));
});

usersRouter.delete('/me/avatar', async (req, res) => {
  const userId = currentUser(req);
  await prisma.$transaction([
    prisma.avatar.deleteMany({ where: { userId } }),
    prisma.userProfile.update({ where: { userId }, data: { avatarUrl: null } }),
  ]);
  res.json(await loadMe(userId));
});

const wrongPassword = () => new AppError(403, 'WRONG_PASSWORD', 'Kata sandi saat ini salah.');

/**
 * Sets a new password; Google-only accounts may set a first one. Every session is
 * ended and a fresh one returned, so a stolen session cannot outlive the change.
 */
usersRouter.put('/password', authLimiter, async (req, res) => {
  const userId = currentUser(req);
  const body = parseBody(
    z.object({ currentPassword: z.string().max(72).optional(), newPassword: password }),
    req,
  );
  const user = await prisma.user.findUnique({ where: { id: userId } });
  if (!user) throw notFound('Pengguna');
  if (user.passwordHash) {
    const valid = body.currentPassword && (await bcrypt.compare(body.currentPassword, user.passwordHash));
    if (!valid) throw wrongPassword();
  }
  await prisma.$transaction([
    prisma.user.update({
      where: { id: userId },
      data: { passwordHash: await bcrypt.hash(body.newPassword, BCRYPT_ROUNDS) },
    }),
    prisma.refreshToken.updateMany({ where: { userId, revokedAt: null }, data: { revokedAt: new Date() } }),
  ]);
  res.json(await issueSession(userId));
});

/** Permanently deletes the account. Needs the password, or the email typed out for Google-only accounts. */
usersRouter.delete('/me', authLimiter, async (req, res) => {
  const userId = currentUser(req);
  const body = parseBody(
    z.object({
      password: z.string().max(72).optional(),
      confirmEmail: z.string().trim().toLowerCase().max(191).optional(),
    }),
    req,
  );
  const user = await prisma.user.findUnique({ where: { id: userId } });
  if (!user) throw notFound('Pengguna');
  if (user.passwordHash) {
    const valid = body.password && (await bcrypt.compare(body.password, user.passwordHash));
    if (!valid) throw new AppError(403, 'WRONG_PASSWORD', 'Kata sandi salah.');
  } else if (body.confirmEmail !== user.email) {
    throw new AppError(400, 'CONFIRMATION_MISMATCH', 'Email konfirmasi tidak cocok.');
  }
  // Pantry rows point at the user's private ingredients, so they go first.
  await prisma.$transaction([
    prisma.pantryItem.deleteMany({ where: { userId } }),
    prisma.user.delete({ where: { id: userId } }),
  ]);
  res.status(204).end();
});

/** Public, so image loaders can fetch photos without credentials; ids are unguessable. */
export const avatarsRouter = Router();

avatarsRouter.get('/:id', async (req, res) => {
  const avatar = await prisma.avatar.findUnique({ where: { id: req.params.id } });
  if (!avatar) throw notFound('Foto');
  res.set('Cache-Control', 'public, max-age=31536000, immutable').type(avatar.mime).send(Buffer.from(avatar.data));
});
