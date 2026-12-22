#define IPAD   (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad)

// VoltNav: the translations are shared with Organic Maps and regenerated from its files, so they are renamed when read.
static inline NSString * VoltNavName(NSString * str)
{
  return [[str stringByReplacingOccurrencesOfString:@"Organic Maps" withString:@"VoltNav"]
      stringByReplacingOccurrencesOfString:@"https://omaps.app/get?kmz"
                                withString:@"https://volt.hexoria.fr/"];
}

#define L(str) VoltNavName(NSLocalizedString(str, nil))
