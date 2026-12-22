/// VoltNav: the accounts of Organic Maps are not ours. Its credit stays in the copyright page.
enum SocialMedia: CaseIterable {
  case github
  case email

  var link: String {
    switch self {
    case .github:
      return "https://github.com/GuillaumeDavid23/volt/"
    case .email:
      return AppConstants.contactEmail
    }
  }

  var image: UIImage {
    switch self {
    case .github:
      return UIImage(named: "ic_social_media_github")!
    case .email:
      return UIImage(named: "ic_social_media_mail")!
    }
  }
}
