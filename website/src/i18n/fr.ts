// UI labels. Page copy lives in the pages themselves (French first); this dictionary covers the shared chrome
// so an English edition only has to translate pages, not hunt strings in components.
export const fr = {
  'site.name': 'VoltNav',
  'site.tagline': "L'électrique, en toute simplicité.",
  'site.description':
    'VoltNav, le GPS français pensé pour les véhicules électriques : itinéraires calculés selon votre batterie, recharges anticipées, cartes hors connexion. Développé par Hexoria.',
  'nav.home': 'Accueil',
  'nav.features': 'Fonctionnalités',
  'nav.compat': 'Compatibilité',
  'nav.demo': 'Démonstration',
  'nav.support': 'Assistance',
  'nav.versions': 'Versions',
  'nav.menu': 'Menu',
  'nav.close': 'Fermer',
  'nav.skip': 'Aller au contenu',
  'footer.legal': 'Informations légales',
  'footer.privacy': 'Confidentialité',
  'footer.deletion': 'Supprimer vos données',
  'footer.terms': "Conditions d'utilisation",
  'footer.notice': 'Mentions légales',
  'footer.publisher': 'VoltNav est développé par Hexoria, à Boufflers (Somme).',
  'footer.osm': "Cartes : © les contributeurs d'OpenStreetMap. VoltNav est fondé sur le logiciel libre Organic Maps.",
  'footer.status': 'Alpha privée en cours. Application Android, pas encore disponible sur Google Play.',
  'draft.banner': 'Brouillon en attente de validation : ce texte n’est pas encore publié.',
  'draft.toValidate': 'À valider',
  'pending.title': 'Contenu en préparation',
  'pending.text': 'Cette partie sera publiée dès que son contenu aura été vérifié.',
} as const;

export type UiKey = keyof typeof fr;
