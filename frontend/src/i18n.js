import i18n from 'i18next';
import { initReactI18next } from 'react-i18next';
import LanguageDetector from 'i18next-browser-languagedetector';

import en from './locales/en.json';
import de from './locales/de.json';
import it from './locales/it.json';
import fr from './locales/fr.json';
import ro from './locales/ro.json';
import { vocabularyTranslations } from './vocabulary';

// The words of billing documents and handover protocols are generated from the ontology (see vocabulary.js), not kept in the locale files.
const merge = (base, extra) => Object.entries(extra).reduce(
  (result, [key, value]) => ({ ...result, [key]: value && typeof value === 'object' ? merge(base[key] || {}, value) : value }),
  { ...base }
);
const withVocabulary = (language, locale) => merge(locale, vocabularyTranslations(language));

i18n
  .use(LanguageDetector)
  .use(initReactI18next)
  .init({
    resources: {
      en: { translation: withVocabulary('en', en) },
      de: { translation: withVocabulary('de', de) },
      it: { translation: withVocabulary('it', it) },
      fr: { translation: withVocabulary('fr', fr) },
      ro: { translation: withVocabulary('ro', ro) }
    },
    fallbackLng: 'en',
    interpolation: {
      escapeValue: false
    },
    detection: {
      order: ['localStorage', 'navigator'],
      caches: ['localStorage']
    }
  });

export default i18n;
