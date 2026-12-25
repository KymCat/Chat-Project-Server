import json
import os
import subprocess


REGION = "ap-northeast-2"
PARAMETER_PATH = "/chatproject/prod/config"
SECRET_NAME = "chatproject/prod/application-secrets"
JAVA = "/usr/bin/java"
JAR = "/opt/chatproject/chatproject.jar"


def aws_json(*args):
    output = subprocess.check_output(
        ["aws", *args, "--region", REGION, "--output", "json", "--no-cli-pager"],
        encoding="utf-8",
    )
    return json.loads(output)


def main():
    parameters = aws_json(
        "ssm", "get-parameters-by-path",
        "--path", PARAMETER_PATH,
        "--with-decryption",
    )
    config = {
        parameter["Name"].rsplit("/", 1)[-1]: parameter["Value"]
        for parameter in parameters["Parameters"]
    }

    secret = aws_json(
        "secretsmanager", "get-secret-value", "--secret-id", SECRET_NAME
    )
    config.update(json.loads(secret["SecretString"]))

    active_profiles = config.get("SPRING_PROFILES_ACTIVE", "").split(",")
    if not {"prod", "s3"}.issubset(profile.strip() for profile in active_profiles):
        raise SystemExit("SPRING_PROFILES_ACTIVE must include prod and s3.")

    environment = os.environ.copy()
    environment.update(config)
    os.execve(JAVA, [JAVA, "-jar", JAR], environment)


if __name__ == "__main__":
    main()
