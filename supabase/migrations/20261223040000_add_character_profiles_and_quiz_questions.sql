-- Public, read-only data model for the existing Conan character directory and four-choice quizzes.
-- Draft content stays private; staff writes will be introduced behind authenticated server-side workflows.
CREATE TABLE IF NOT EXISTS public.character_profiles (
  id text PRIMARY KEY,
  slug text NOT NULL UNIQUE,
  name text NOT NULL,
  aliases text[] NOT NULL DEFAULT '{}',
  biography text,
  image_url text,
  status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft','published','archived')),
  published_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.quiz_questions (
  id text PRIMARY KEY,
  question text NOT NULL,
  options jsonb NOT NULL CHECK (
    jsonb_typeof(options) = 'array' AND jsonb_array_length(options) = 4
  ),
  correct_option smallint NOT NULL CHECK (correct_option BETWEEN 0 AND 3),
  explanation text,
  category text,
  difficulty text NOT NULL DEFAULT 'normal' CHECK (difficulty IN ('easy','normal','hard')),
  status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft','published','archived')),
  published_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS character_profiles_published_idx
  ON public.character_profiles (name) WHERE status = 'published';
CREATE INDEX IF NOT EXISTS quiz_questions_published_idx
  ON public.quiz_questions (category, difficulty, created_at)
  WHERE status = 'published';

ALTER TABLE public.character_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.quiz_questions ENABLE ROW LEVEL SECURITY;

GRANT SELECT ON public.character_profiles, public.quiz_questions TO anon, authenticated;

DROP POLICY IF EXISTS character_profiles_public_read ON public.character_profiles;
CREATE POLICY character_profiles_public_read ON public.character_profiles
  FOR SELECT TO anon, authenticated USING (status = 'published');

DROP POLICY IF EXISTS quiz_questions_public_read ON public.quiz_questions;
CREATE POLICY quiz_questions_public_read ON public.quiz_questions
  FOR SELECT TO anon, authenticated USING (status = 'published');

REVOKE INSERT, UPDATE, DELETE ON public.character_profiles, public.quiz_questions FROM anon, authenticated;
